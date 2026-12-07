package net.lazz.core.reflection

import net.lazz.core.services.module.runtime.ModuleClassLoader
import java.util.concurrent.ConcurrentHashMap

/**
 * Reflection helper.
 *
 * V2 rule: no process-wide cache may store a `Class` loaded by a module class loader.
 * Module-scoped lookups are cached inside [ModuleClassLoader] and die with it. The
 * loader-independent cache only contains classes visible to the engine loader.
 */
object ClassAccessor {

    private val engineClassCache = ConcurrentHashMap<String, Class<*>>()

    fun getClass(className: String): Class<*>? {
        engineClassCache[className]?.let { return it }

        return try {
            Class.forName(className).also { engineClassCache[className] = it }
        } catch (_: ClassNotFoundException) {
            null
        } catch (_: NoClassDefFoundError) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    fun getClass(className: String, classLoader: ClassLoader): Class<*>? {
        if (classLoader is ModuleClassLoader) {
            return classLoader.cachedClass(className)
        }

        // Unknown loaders are not cached: a strong cache here would pin the loader.
        return try {
            Class.forName(className, true, classLoader)
        } catch (_: ClassNotFoundException) {
            null
        } catch (_: NoClassDefFoundError) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    fun classExists(className: String): Boolean {
        return getClass(className) != null
    }

    fun classExists(className: String, classLoader: ClassLoader): Boolean {
        return getClass(className, classLoader) != null
    }

    fun assignableFrom(superClassName: String, subClassName: String): Boolean {
        val superClass = getClass(superClassName)
        val subClass = getClass(subClassName)
        return assignableFrom(superClass, subClass)
    }

    fun assignableFrom(superClass: Class<*>?, subClass: Class<*>?): Boolean {
        if (superClass == null || subClass == null) return false
        return superClass.isAssignableFrom(subClass)
    }

    fun assignableFrom(superClass: Class<*>, subClassName: String): Boolean {
        val subClass = getClass(subClassName)
        return assignableFrom(superClass, subClass)
    }

    fun assignableFrom(superClassName: String, subClass: Class<*>): Boolean {
        val superClass = getClass(superClassName)
        return assignableFrom(superClass, subClass)
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> newInstance(className: String): T? {
        val clazz = getClass(className) ?: return null

        return try {
            clazz.getDeclaredConstructor().newInstance() as T
        } catch (_: Exception) {
            null
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> newInstance(
        className: String,
        parameterTypes: Array<Class<*>>,
        vararg args: Any?
    ): T? {
        val clazz = getClass(className) ?: return null

        return try {
            val constructor = clazz.getDeclaredConstructor(*parameterTypes)
            constructor.isAccessible = true
            constructor.newInstance(*args) as T
        } catch (_: Exception) {
            null
        }
    }

    fun getSimpleName(className: String): String? {
        return getClass(className)?.simpleName
    }

    fun getPackageName(className: String): String? {
        return getClass(className)?.`package`?.name
    }

    /** Clears only engine-loader classes; module caches are owned by their loader. */
    fun clearCache() {
        engineClassCache.clear()
    }

    fun clearCache(classLoader: ClassLoader) {
        if (classLoader is ModuleClassLoader) {
            classLoader.clearClassCache()
        }
    }

    fun getCacheSize(): Int {
        return engineClassCache.size
    }
}
