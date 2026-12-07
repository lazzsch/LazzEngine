package net.lazz.core.services.module.runtime

import java.io.IOException
import java.net.URL
import java.net.URLClassLoader
import java.util.Collections
import java.util.Enumeration

/**
 * Class loader for one module generation.
 *
 * Resolution order (documented in CLASSLOADER_ARCHITECTURE.md):
 *
 * 1. already loaded classes;
 * 2. an explicitly exported package of a declared dependency (owner loader);
 * 3. parent-first engine/platform namespaces (Paper, Kotlin, LazzEngine, ...);
 * 4. the module's own jar (child-first, including bundled libraries);
 * 5. the parent loader as a final fallback.
 *
 * Step 2 makes shared API contracts keep a single class identity. Step 4 keeps
 * private libraries isolated even when two modules bundle different versions.
 */
class ModuleClassLoader(
    moduleId: String,
    urls: Array<URL>,
    parent: ClassLoader,
    private val ownPackages: Set<String> = emptySet(),
    private val sharedPackages: Map<String, ClassLoader> = emptyMap(),
    private val parentFirstPrefixes: List<String> = DEFAULT_PARENT_FIRST
) : URLClassLoader(urls, parent) {

    val moduleId: String = moduleId.lowercase()

    @Volatile
    private var closed: Boolean = false

    private val classCache = java.util.concurrent.ConcurrentHashMap<String, Class<*>>()

    private val sharedByLength: List<Pair<String, ClassLoader>> =
        sharedPackages.entries
            .map { it.key to it.value }
            .sortedByDescending { it.first.length }

    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        check(!closed) { "Module class loader '$moduleId' is already closed" }
        synchronized(getClassLoadingLock(name)) {
            findLoadedClass(name)?.let { return it }

            val shared = sharedLoaderFor(name)
            if (shared != null && shared !== this) {
                val loaded = Class.forName(name, false, shared)
                if (resolve) resolveClass(loaded)
                return loaded
            }

            if (isParentFirst(name)) {
                return super.loadClass(name, resolve)
            }

            try {
                val loaded = findClass(name)
                if (resolve) resolveClass(loaded)
                return loaded
            } catch (_: ClassNotFoundException) {
                // Fall through to the parent for optional platform dependencies.
            }

            return super.loadClass(name, resolve)
        }
    }

    override fun getResource(name: String): URL? {
        val resourceName = name.replace('/', '.')

        sharedLoaderFor(resourceName)?.let { owner ->
            if (owner !== this) {
                owner.getResource(name)?.let { return it }
            }
        }

        return findResource(name) ?: parent?.getResource(name)
    }

    override fun getResources(name: String): Enumeration<URL> {
        val resourceName = name.replace('/', '.')
        val shared = sharedLoaderFor(resourceName)

        if (shared != null && shared !== this) {
            return shared.getResources(name)
        }

        val own = findResources(name)
        val parentResources = parent?.getResources(name)
            ?: Collections.emptyEnumeration()

        return Collections.enumeration(
            buildList {
                own.asSequence().forEach { add(it) }
                parentResources.asSequence().forEach { add(it) }
            }
        )
    }

    /**
     * Loader-scoped class cache. It cannot outlive this loader, which is the whole point:
     * a global cache keyed by class name or loader hash is a reload leak.
     */
    fun cachedClass(name: String): Class<*>? {
        classCache[name]?.let { return it }

        return try {
            Class.forName(name, true, this).also { classCache[name] = it }
        } catch (_: ClassNotFoundException) {
            null
        } catch (_: NoClassDefFoundError) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    fun clearClassCache() {
        classCache.clear()
    }

    fun cachedClassCount(): Int = classCache.size

    override fun close() {
        if (closed) return
        closed = true
        classCache.clear()
        super.close()
    }

    val isClosed: Boolean
        get() = closed

    fun describe(): ClassLoaderDiagnostics = ClassLoaderDiagnostics(
        moduleId = moduleId,
        urls = getURLs().map { it.toString() },
        ownPackages = ownPackages.toSortedSet(),
        sharedPackages = sharedPackages.keys.toSortedSet(),
        parent = parent?.javaClass?.name,
        closed = closed
    )

    private fun sharedLoaderFor(className: String): ClassLoader? {
        for ((pkg, loader) in sharedByLength) {
            if (className == pkg || className.startsWith("$pkg.")) {
                return loader
            }
        }
        return null
    }

    private fun isParentFirst(name: String): Boolean {
        return parentFirstPrefixes.any { name.startsWith(it) }
    }

    companion object {
        val DEFAULT_PARENT_FIRST: List<String> = listOf(
            "java.",
            "javax.",
            "jdk.",
            "sun.",
            "com.sun.",
            "kotlin.",
            "org.bukkit.",
            "org.spigotmc.",
            "io.papermc.",
            "com.destroystokyo.",
            "net.md_5.",
            "net.kyori.",
            "net.lazz.core.",
            "net.lazz.api.",
            "net.lazz.shaded.",
            "org.yaml.snakeyaml.",
            "com.google.gson.",
            "org.slf4j."
        )
    }
}

data class ClassLoaderDiagnostics(
    val moduleId: String,
    val urls: List<String>,
    val ownPackages: Set<String>,
    val sharedPackages: Set<String>,
    val parent: String?,
    val closed: Boolean
)
