package net.lazz.core.services.module.runtime

import java.util.Locale
import java.util.TreeMap

data class SharedPackageOwner(
    val moduleId: String,
    val generation: Long,
    val packages: Set<String>,
    val classLoader: ClassLoader
)

class DuplicateSharedPackageException(message: String) : IllegalStateException(message)

/**
 * Registry of packages a module explicitly exports to its dependents.
 *
 * There is deliberately no "global API class loader". A consumer gets a map of
 * package -> owning loader built from its declared dependencies only. The owner of a
 * package is unique among active modules, which guarantees one class identity per
 * shared contract inside an active generation.
 */
class SharedApiRegistry {

    private val lock = Any()
    private val owners = TreeMap<String, SharedPackageOwner>() // moduleId -> owner
    private val packageIndex = TreeMap<String, String>() // package -> moduleId

    fun declare(moduleId: String, generation: Long, packages: Collection<String>, classLoader: ClassLoader) {
        val normalizedModule = moduleId.lowercase(Locale.ROOT)
        val normalizedPackages = packages
            .map { it.trim().trimEnd('.') }
            .filter { it.isNotEmpty() }
            .toSortedSet()

        normalizedPackages.forEach { pkg ->
            require(pkg.matches(PACKAGE_PATTERN)) {
                "Invalid exported package '$pkg' declared by module '$normalizedModule'"
            }
            require(!pkg.startsWith("java.") && !pkg.startsWith("javax.") &&
                !pkg.startsWith("kotlin.") && !pkg.startsWith("org.bukkit.") &&
                !pkg.startsWith("io.papermc.") && !pkg.startsWith("net.lazz.core.")
            ) {
                "Module '$normalizedModule' cannot export reserved package '$pkg'"
            }
        }

        synchronized(lock) {
            if (owners.containsKey(normalizedModule)) {
                throw DuplicateSharedPackageException(
                    "Module '$normalizedModule' already declared shared packages in this generation"
                )
            }

            normalizedPackages.forEach { pkg ->
                val existing = packageIndex[pkg]
                if (existing != null && existing != normalizedModule) {
                    throw DuplicateSharedPackageException(
                        "Public package '$pkg' is already exported by module '$existing'; " +
                            "'$normalizedModule' cannot export it too"
                    )
                }
            }

            if (normalizedPackages.isEmpty()) {
                return
            }

            owners[normalizedModule] = SharedPackageOwner(
                moduleId = normalizedModule,
                generation = generation,
                packages = normalizedPackages,
                classLoader = classLoader
            )

            normalizedPackages.forEach { packageIndex[it] = normalizedModule }
        }
    }

    fun remove(moduleId: String) {
        val normalized = moduleId.lowercase(Locale.ROOT)
        synchronized(lock) {
            val owner = owners.remove(normalized) ?: return
            owner.packages.forEach { pkg ->
                if (packageIndex[pkg] == normalized) {
                    packageIndex.remove(pkg)
                }
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            owners.clear()
            packageIndex.clear()
        }
    }

    fun packagesOf(moduleId: String): Set<String> {
        synchronized(lock) {
            return owners[moduleId.lowercase(Locale.ROOT)]?.packages ?: emptySet()
        }
    }

    fun loaderOf(moduleId: String): ClassLoader? {
        synchronized(lock) {
            return owners[moduleId.lowercase(Locale.ROOT)]?.classLoader
        }
    }

    fun generationOf(moduleId: String): Long? {
        synchronized(lock) {
            return owners[moduleId.lowercase(Locale.ROOT)]?.generation
        }
    }

    /**
     * Resolves the owner loader for a fully-qualified class or resource name using the
     * longest matching exported package.
     */
    fun resolve(className: String): ClassLoader? {
        synchronized(lock) {
            var candidate: String? = null

            for (pkg in packageIndex.keys) {
                if (className == pkg || className.startsWith("$pkg.")) {
                    if (candidate == null || pkg.length > candidate.length) {
                        candidate = pkg
                    }
                }
            }

            val owner = candidate?.let { packageIndex[it] } ?: return null
            return owners[owner]?.classLoader
        }
    }

    fun resolveOwner(className: String): String? {
        synchronized(lock) {
            var candidate: String? = null

            for (pkg in packageIndex.keys) {
                if (className == pkg || className.startsWith("$pkg.")) {
                    if (candidate == null || pkg.length > candidate.length) {
                        candidate = pkg
                    }
                }
            }

            return candidate?.let { packageIndex[it] }
        }
    }

    /** Loader map for the direct dependencies of a consumer. */
    fun sharedPackagesFor(dependencies: Collection<String>): Map<String, ClassLoader> {
        synchronized(lock) {
            val result = TreeMap<String, ClassLoader>()

            dependencies.forEach { dependency ->
                val owner = owners[dependency.lowercase(Locale.ROOT)] ?: return@forEach
                owner.packages.forEach { pkg ->
                    result[pkg] = owner.classLoader
                }
            }

            return result
        }
    }

    fun snapshot(): List<SharedPackageOwner> {
        synchronized(lock) {
            return owners.values.toList()
        }
    }

    fun duplicatePackages(): Map<String, List<String>> {
        synchronized(lock) {
            val result = mutableMapOf<String, MutableList<String>>()
            owners.values.forEach { owner ->
                owner.packages.forEach { pkg ->
                    result.getOrPut(pkg) { mutableListOf() }.add(owner.moduleId)
                }
            }
            return result.filterValues { it.size > 1 }
        }
    }

    companion object {
        private val PACKAGE_PATTERN = Regex("""^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)*$""")
    }
}
