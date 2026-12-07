package net.lazz.core.services.module.runtime

import japicmp.cmp.JApiCmpArchive
import japicmp.cmp.JarArchiveComparator
import japicmp.cmp.JarArchiveComparatorOptions
import java.io.File
import java.net.JarURLConnection
import java.net.URLClassLoader

data class ApiCompatibilityIssue(val className: String, val member: String, val reason: String)

/**
 * Binary class-file comparison for exported module packages. Japicmp handles JVM
 * member modifiers, descriptors, class/interface changes, hierarchy, inherited and
 * default members, and synthetic bridge methods. Kotlin metadata/source semantics and
 * behavioral compatibility remain outside the guarantees of binary comparison.
 * Any comparison failure propagates to the update validator, which rejects the update.
 */
object ApiCompatibilityChecker {
    fun check(
        oldJar: File,
        newJar: File,
        exportedPackages: Collection<String>,
        parent: ClassLoader
    ): List<ApiCompatibilityIssue> {
        require(oldJar.isFile && newJar.isFile) { "Both module jars must exist for binary compatibility analysis" }
        val packages = exportedPackages.map { it.trim().trimEnd('.') }.filter(String::isNotEmpty)
        if (packages.isEmpty()) return emptyList()

        val parentClasspath = classpathOf(parent)
        val options = JarArchiveComparatorOptions().apply {
            setIncludeSynthetic(true)
            setClassPathMode(JarArchiveComparatorOptions.ClassPathMode.TWO_SEPARATE_CLASSPATHS)
            // Japicmp resolves descriptors and supertypes while comparing classes. The
            // two module jars contain their own non-exported API/bridge types; the
            // runtime parent contributes Core, API and server classes referenced by
            // exported signatures. Without these entries a valid additive update can
            // fail closed as "class not found" before compatibility is assessed.
            setOldClassPath((parentClasspath + oldJar.absolutePath).distinct())
            setNewClassPath((parentClasspath + newJar.absolutePath).distinct())
        }
        val comparator = JarArchiveComparator(options)
        val changed = comparator.compare(JApiCmpArchive(oldJar, "old"), JApiCmpArchive(newJar, "new"))
        return changed.asSequence()
            .filter { c -> packages.any { c.fullyQualifiedName.startsWith("$it.") } }
            .filterNot { it.isBinaryCompatible }
            .flatMap { type ->
                val typeDetails = type.compatibilityChanges.joinToString { it.toString() }
                    .ifBlank { "binary-incompatible class-file change" }
                val members = buildList {
                    type.methods.filterNot { it.isBinaryCompatible }.forEach { method ->
                        add("method ${method.name}" to method.compatibilityChanges.joinToString { it.toString() })
                    }
                    type.fields.filterNot { it.isBinaryCompatible }.forEach { field ->
                        add("field ${field.name}" to field.compatibilityChanges.joinToString { it.toString() })
                    }
                    type.constructors.filterNot { it.isBinaryCompatible }.forEach { constructor ->
                        add("constructor $constructor" to constructor.compatibilityChanges.joinToString { it.toString() })
                    }
                }
                if (members.isEmpty()) {
                    sequenceOf(ApiCompatibilityIssue(type.fullyQualifiedName, "<class/hierarchy>", typeDetails))
                } else {
                    members.asSequence().map { (member, details) ->
                        ApiCompatibilityIssue(
                            type.fullyQualifiedName,
                            member,
                            details.ifBlank { typeDetails }
                        )
                    }
                }
            }
            .toList()
    }

    private fun classpathOf(loader: ClassLoader): List<String> = buildList {
        generateSequence(loader) { it.parent }.forEach { current ->
            if (current is URLClassLoader) {
                current.urLs.mapNotNullTo(this) { url ->
                    runCatching { File(url.toURI()) }
                        .getOrNull()
                        ?.takeIf(File::isFile)
                        ?.absolutePath
                }
            }
        }
        System.getProperty("java.class.path")
            ?.split(File.pathSeparator)
            ?.filter { it.isNotBlank() }
            ?.mapNotNullTo(this) { File(it).takeIf(File::exists)?.absolutePath }

        // Plugin classloaders are not necessarily URLClassLoaders (Paper has its own
        // loader). Resolve their code-source archive without depending on Paper APIs.
        val resource = loader.getResource("net/lazz/core/services/module/api/ModuleApiProvider.class")
        runCatching {
            val connection = resource?.openConnection() as? JarURLConnection
            connection?.jarFileURL?.toURI()?.let(::File)?.takeIf(File::isFile)?.absolutePath
        }.getOrNull()?.let(::add)
    }.distinct()
}
