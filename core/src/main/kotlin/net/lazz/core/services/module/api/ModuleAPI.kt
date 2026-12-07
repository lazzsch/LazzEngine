package net.lazz.core.services.module.api

import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.runtime.ModuleServiceRegistry
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

object ModuleAPI {

    @Volatile
    private var _manager: ModuleService? = null

    val manager: ModuleService
        get() = _manager ?: throw IllegalStateException("ModuleAPI not initialized")

    fun init(manager: ModuleService) {
        this._manager = manager
    }

    /** Clears all static bridges on plugin disable (no reference may outlive the plugin). */
    fun reset() {
        globalApis.clear()
        apiOwners.clear()
        _manager = null
    }

    /** Typed service registry (V2). Prefer this over string-based lookups. */
    fun services(): ModuleServiceRegistry = manager.typedServices

    // ================= GLOBAL API REGISTRY =================

    private val globalApis = ConcurrentHashMap<String, Any>()
    private val apiOwners = ConcurrentHashMap<String, String>() // api -> moduleId

    private fun normalize(api: String) = api.lowercase(Locale.ROOT)

    fun registerGlobal(api: String, instance: Any, moduleId: String) {
        val key = normalize(api)

        val existingOwner = apiOwners[key]

        if (existingOwner != null && existingOwner != moduleId) {
            manager.logger.warn(
                "Global API '$api' already registered by '$existingOwner' — overriding with '$moduleId'"
            )
        }

        globalApis[key] = instance
        apiOwners[key] = moduleId

        manager.logger.debug("[Module:$moduleId] API registered globally: $api")
    }

    fun <T : Any> registerGlobal(key: ModuleApiKey<T>, instance: T, moduleId: String) {
        registerGlobal(key.name, instance, moduleId)

        val version = manager.getDescription(moduleId)?.version ?: "0.0.0"
        manager.typedServices.register(
            contract = key.type,
            instance = instance,
            owner = moduleId,
            version = version,
            generation = manager.generationOf(moduleId)
        )
    }

    fun unregisterGlobal(api: String) {
        val key = normalize(api)

        val owner = apiOwners.remove(key)
        if (globalApis.remove(key) != null) {
            manager.logger.debug("Global API removed: $api (owner=$owner)")
        }
    }

    fun unregisterAll(moduleId: String) {

        val toRemove = apiOwners
            .filterValues { it == moduleId }
            .keys

        toRemove.forEach { key ->
            globalApis.remove(key)
            apiOwners.remove(key)

            manager.logger.debug("[Module:$moduleId] API removed: $key")
        }

        manager.typedServices.unregisterOwner(moduleId)
    }

    fun get(api: String): Any? {
        return globalApis[normalize(api)]
    }

    fun <T : Any> get(key: ModuleApiKey<T>): T? {
        val instance = get(key.name) ?: return null

        if (!key.type.java.isInstance(instance)) {
            throw IllegalStateException(
                "API '${key.name}' is registered as ${instance.javaClass.name}, not ${key.type.qualifiedName}"
            )
        }

        @Suppress("UNCHECKED_CAST")
        return instance as T
    }

    fun require(api: String): Any {
        return get(api)
            ?: throw IllegalStateException("API '$api' not found")
    }

    fun <T : Any> require(key: ModuleApiKey<T>): T {
        return get(key)
            ?: throw IllegalStateException("API '${key.name}' not found")
    }

    /** Typed lookup with dependent enforcement and generation checks. */
    fun <T : Any> require(key: ModuleApiKey<T>, consumer: String): T {
        return manager.typedServices.require(key.type, consumer)
    }

    fun <T : Any> getOrNull(key: ModuleApiKey<T>, consumer: String): T? {
        return manager.typedServices.getOrNull(key.type, consumer)
    }

    fun <T : Any, R> withLease(key: ModuleApiKey<T>, consumer: String, block: (T) -> R): R {
        return manager.typedServices.withLease(key.type, consumer, block)
    }

    fun has(api: String): Boolean {
        return get(api) != null
    }

    fun has(key: ModuleApiKey<*>): Boolean {
        return has(key.name)
    }

    @Deprecated("Use ModuleApiKey<T> and the typed registry")
    inline fun <reified T : Any> getAs(api: String): T? {
        val instance = get(api) ?: return null

        if (instance !is T) {
            throw IllegalStateException(
                "API '$api' is registered as ${instance.javaClass.name}, not ${T::class.qualifiedName}"
            )
        }

        return instance
    }

    @Deprecated("Use ModuleApiKey<T> and the typed registry")
    inline fun <reified T : Any> requireAs(api: String): T {
        return getAs<T>(api)
            ?: throw IllegalStateException("API '$api' not found")
    }

    // ================= CALL =================

    @Deprecated("Use a typed API contract and ModuleAPI.require(key, consumer)")
    fun call(api: String, method: String, vararg args: Any?): Any? {

        val instance = get(api)
            ?: throw IllegalStateException("API '$api' not found")

        if (instance is ModuleCallable) {
            return try {
                instance.call(method, *args)
            } catch (e: Exception) {
                throw RuntimeException(
                    "Error in ModuleCallable: $api -> $method",
                    e
                )
            }
        }

        val reflect = ReflectAPI(instance)

        return try {
            reflect.call(method, *args)
        } catch (ex: Exception) {
            throw RuntimeException(
                "Reflection call failed: $api -> $method (${ex.message})",
                ex
            )
        }
    }

    @Deprecated("Use a typed API contract and ModuleAPI.withLease(...)")
    inline fun <reified T> callAs(api: String, method: String, vararg args: Any?): T? {
        val result = call(api, method, *args)
        return result as? T
    }

    // ================= DEBUG =================

    fun list(): Set<String> {
        return globalApis.keys
    }
}
