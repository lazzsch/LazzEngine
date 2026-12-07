package net.lazz.core.services.module.runtime

import net.lazz.core.services.module.model.ModuleDescription
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.io.File
import java.util.zip.ZipFile

data class ModuleJarInspection(
    val file: File,
    val descriptor: ModuleDescription?,
    val descriptorEntry: String?,
    val classes: Set<String>,
    val issues: List<JarIssue>,
    val duplicateEntries: Set<String>
) {
    val isValid: Boolean
        get() = descriptor != null && issues.none { it.blocking }

    fun classNameSet(): Set<String> = classes
}

data class JarIssue(
    val message: String,
    val blocking: Boolean
)

/**
 * Reads the module descriptor and validates the jar without loading module classes.
 * Validation runs before an active module is touched, which is what makes a safe
 * update possible.
 */
object ModuleJarReader {

    private val RESERVED_EXPORTS = listOf(
        "java", "javax", "jdk", "sun", "kotlin", "org.bukkit", "io.papermc",
        "net.lazz.core", "net.lazz.shaded"
    )

    fun inspect(file: File, expectedId: String? = null): ModuleJarInspection {
        val issues = mutableListOf<JarIssue>()

        if (!file.exists() || !file.isFile) {
            return ModuleJarInspection(
                file, null, null, emptySet(),
                listOf(JarIssue("Module jar does not exist: ${file.absolutePath}", true)),
                emptySet()
            )
        }

        val entries = mutableListOf<String>()
        val duplicateEntries = mutableSetOf<String>()
        var descriptorEntry: String? = null
        var descriptor: ModuleDescription? = null

        try {
            ZipFile(file).use { zip ->
                val seen = mutableSetOf<String>()

                zip.entries().asSequence().forEach { entry ->
                    if (!entry.isDirectory) {
                        if (!seen.add(entry.name)) {
                            duplicateEntries += entry.name
                        }
                        entries += entry.name
                    }

                    if (entry.name.startsWith("module-") &&
                        entry.name.endsWith(".yml") &&
                        !entry.name.contains('/')
                    ) {
                        if (descriptorEntry == null) {
                            descriptorEntry = entry.name
                        } else {
                            issues += JarIssue(
                                "Multiple module descriptors found: '$descriptorEntry', '${entry.name}'",
                                true
                            )
                        }
                    }
                }

                if (descriptorEntry == null) {
                    issues += JarIssue("No module-*.yml descriptor found in ${file.name}", true)
                } else {
                    zip.getInputStream(zip.getEntry(descriptorEntry)).use { input ->
                        descriptor = parseDescriptor(input, issues)
                    }
                }
            }
        } catch (ex: Exception) {
            issues += JarIssue("Invalid jar ${file.name}: ${ex.message}", true)
            return ModuleJarInspection(file, null, descriptorEntry, entries.toSet(), issues, duplicateEntries)
        }

        val classes = entries
            .filter { it.endsWith(".class") }
            .map { it.removeSuffix(".class").replace('/', '.') }
            .toSet()

        val resolved = descriptor

        if (resolved != null) {
            validateDescriptor(resolved, classes, expectedId, issues)
        }

        if (duplicateEntries.isNotEmpty()) {
            issues += JarIssue(
                "Duplicate jar entries (zip-slip/overlap risk): ${duplicateEntries.joinToString(", ")}",
                true
            )
        }

        return ModuleJarInspection(
            file = file,
            descriptor = resolved,
            descriptorEntry = descriptorEntry,
            classes = classes,
            issues = issues,
            duplicateEntries = duplicateEntries
        )
    }

    private fun parseDescriptor(input: java.io.InputStream, issues: MutableList<JarIssue>): ModuleDescription? {
        val yaml = Yaml(SafeConstructor(LoaderOptions())).load<Any?>(input)

        val map = yaml as? Map<*, *>
        if (map == null) {
            issues += JarIssue("Module descriptor is not a YAML map", true)
            return null
        }

        val id = map["id"]?.toString()?.trim()
        val name = map["name"]?.toString()?.trim()
        val main = map["main"]?.toString()?.trim()
        val packageName = map["package"]?.toString()?.trim()
        val version = map["version"]?.toString()?.trim()

        if (id.isNullOrBlank()) issues += JarIssue("Descriptor field 'id' is required", true)
        if (name.isNullOrBlank()) issues += JarIssue("Descriptor field 'name' is required", true)
        if (main.isNullOrBlank()) issues += JarIssue("Descriptor field 'main' is required", true)
        if (packageName.isNullOrBlank()) issues += JarIssue("Descriptor field 'package' is required", true)
        if (version.isNullOrBlank()) issues += JarIssue("Descriptor field 'version' is required", true)

        if (listOf(id, name, main, packageName, version).any { it.isNullOrBlank() }) {
            return null
        }

        if (id != id!!.lowercase()) {
            issues += JarIssue("Descriptor id '$id' must be lowercase", true)
        }

        if (!id.matches(Regex("^[a-z0-9][a-z0-9_-]{0,63}$"))) {
            issues += JarIssue(
                "Descriptor id '$id' must match [a-z0-9][a-z0-9_-]{0,63} (no path separators)",
                true
            )
        }

        val dependencies = mutableListOf<DependencyRequirement>()
        val rawDependencies = map["dependencies"] as? Collection<*>

        rawDependencies?.forEach { raw ->
            when (raw) {
                is String -> dependencies += DependencyRequirement(
                    name = raw.trim(),
                    constraint = VersionConstraint.ANY,
                    required = true
                )
                is Map<*, *> -> {
                    val dependencyName = raw["name"]?.toString()?.trim()
                    if (dependencyName.isNullOrBlank()) {
                        issues += JarIssue("A 'dependencies' entry is missing 'name'", true)
                        return@forEach
                    }

                    val constraintText = raw["version"]?.toString()?.trim()
                    val required = when (val value = raw["required"]) {
                        null -> true
                        is Boolean -> value
                        else -> value.toString().toBooleanStrictOrNull() ?: true
                    }

                    val constraint = try {
                        VersionConstraint.parse(constraintText)
                    } catch (ex: Exception) {
                        issues += JarIssue(
                            "Invalid version constraint '$constraintText' for dependency '$dependencyName': ${ex.message}",
                            true
                        )
                        return@forEach
                    }

                    dependencies += DependencyRequirement(
                        name = dependencyName,
                        constraint = constraint,
                        required = required
                    )
                }
                else -> issues += JarIssue("Unsupported dependency entry: $raw", true)
            }
        }

        val exports = readStringList(map["exports"]) + readStringList(map["apiPackages"])

        val legacyDepends = readStringList(map["depends"])
        val legacySoft = readStringList(map["softDepends"])

        legacyDepends.forEach { dependency ->
            if (dependencies.none { it.name.equals(dependency, true) }) {
                dependencies += DependencyRequirement(dependency, VersionConstraint.ANY, true)
            }
        }

        legacySoft.forEach { dependency ->
            if (dependencies.none { it.name.equals(dependency, true) }) {
                dependencies += DependencyRequirement(dependency, VersionConstraint.ANY, false)
            }
        }

        exports.forEach { pkg ->
            if (RESERVED_EXPORTS.any { pkg == it || pkg.startsWith("$it.") }) {
                issues += JarIssue("Module '$id' cannot export reserved package '$pkg'", true)
            }
        }

        return ModuleDescription(
            id = id,
            name = name!!,
            main = main!!,
            packageName = packageName!!,
            version = version!!,
            depends = legacyDepends,
            softDepends = legacySoft,
            pluginDepends = readStringList(map["pluginDepends"]),
            pluginSoftDepends = readStringList(map["pluginSoftDepends"]),
            dependencies = dependencies,
            exports = exports.distinct()
        )
    }

    private fun validateDescriptor(
        descriptor: ModuleDescription,
        classes: Set<String>,
        expectedId: String?,
        issues: MutableList<JarIssue>
    ) {
        if (expectedId != null && !descriptor.id.equals(expectedId, ignoreCase = true)) {
            issues += JarIssue(
                "Jar contains module '${descriptor.id}' but '${expectedId}' was expected",
                true
            )
        }

        if (descriptor.main !in classes) {
            issues += JarIssue("Main class '${descriptor.main}' is not present in the jar", true)
        }

        if (!descriptor.packageName.matches(Regex("""^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)*$"""))) {
            issues += JarIssue("Invalid package '${descriptor.packageName}'", true)
        }

        if (SemanticVersion.parseOrNull(descriptor.version) == null) {
            issues += JarIssue(
                "Version '${descriptor.version}' is not MAJOR.MINOR.PATCH; version constraints cannot be verified",
                false
            )
        }

        descriptor.requirements().forEach { requirement ->
            if (requirement.name.isBlank()) {
                issues += JarIssue("Blank dependency name in module '${descriptor.id}'", true)
            }
            if (requirement.name.equals(descriptor.id, ignoreCase = true)) {
                issues += JarIssue("Module '${descriptor.id}' depends on itself", true)
            }
        }

        descriptor.exports.forEach { pkg ->
            val hasClass = classes.any { name -> name == pkg || name.startsWith("$pkg.") }
            if (!hasClass) {
                issues += JarIssue(
                    "Exported package '$pkg' has no classes in the jar; consumers would fail to link",
                    true
                )
            }
        }
    }

    private fun readStringList(value: Any?): List<String> {
        val collection = value as? Collection<*> ?: return emptyList()
        return collection
            .mapNotNull { it?.toString()?.trim() }
            .filter { it.isNotEmpty() }
    }
}
