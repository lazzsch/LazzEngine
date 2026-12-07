package net.lazz.core.services.user.data

import kotlin.reflect.KClass
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap

object UserDataProviderRegistry {

    // ================= NEW (BASE REAL) =================

    private val providersById = ConcurrentHashMap<String, UserDataProvider<*>>()
    private val providerOwnersById = ConcurrentHashMap<String, String>()

    // ================= COMPAT (LEGADO) =================

    private val providers = ConcurrentHashMap<KClass<*>, UserDataProvider<*>>()
    private val providerOwners = ConcurrentHashMap<KClass<*>, String>()

    // ================= INTERNAL =================

    private fun resolveId(type: KClass<*>): String {
        val annotation = type.java.getAnnotation(
            net.lazz.core.services.module.service.userdata.UserData::class.java
        )

        return annotation?.id
            ?.ifEmpty { type.simpleName!!.lowercase() }
            ?: type.simpleName!!.lowercase()
    }

    // ================= REGISTER =================

    fun <T : Any> register(
        type: KClass<T>,
        provider: UserDataProvider<T>,
        moduleId: String
    ) = register(resolveId(type), type, provider, moduleId)

    fun <T : Any> register(
        id: String,
        type: KClass<T>,
        provider: UserDataProvider<T>,
        moduleId: String
    ) {
        val normalized = id.trim().lowercase()
        require(normalized.matches(Regex("[a-z0-9][a-z0-9._-]{0,127}"))) { "Invalid user data provider id: $id" }

        val old = providersById.putIfAbsent(normalized, provider)
        require(old == null || old === provider) { "User data provider '$normalized' is already registered" }
        providerOwnersById[normalized] = moduleId

        providers[type] = provider
        providerOwners[type] = moduleId
    }

    fun unregister(id: String, moduleId: String) {
        val normalized = id.lowercase()
        if (providerOwnersById[normalized] != moduleId) return
        val provider = providersById.remove(normalized)
        providerOwnersById.remove(normalized)
        val types = providers.entries.filter { it.value === provider }.map { it.key }
        types.forEach { providers.remove(it); providerOwners.remove(it) }
    }

    inline fun <reified T : Any> register(
        provider: UserDataProvider<T>,
        moduleId: String
    ) {
        register(T::class, provider, moduleId)
    }

    // ================= GET =================

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> get(id: String): UserDataProvider<T>? {
        return providersById[id.lowercase()] as? UserDataProvider<T>
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> get(type: KClass<T>): UserDataProvider<T>? {
        val id = resolveId(type)
        return get(id)
    }

    fun getAll(): Map<KClass<*>, UserDataProvider<*>> = providers

    fun getAllById(): Map<String, UserDataProvider<*>> = providersById

    fun getId(provider: UserDataProvider<*>): String? = providersById.entries.firstOrNull { it.value === provider }?.key

    // ================= GET BY MODULE =================

    fun getByModule(moduleId: String): List<Pair<KClass<*>, UserDataProvider<*>>> {
        return providerOwners
            .filter { it.value == moduleId }
            .mapNotNull { (type, _) ->
                val provider = providers[type] ?: return@mapNotNull null
                type to provider
            }
    }

    fun getByModuleId(moduleId: String): List<Pair<String, UserDataProvider<*>>> {
        return providerOwnersById
            .filter { it.value == moduleId }
            .mapNotNull { (id, _) ->
                val provider = providersById[id] ?: return@mapNotNull null
                id to provider
            }
    }

    // ================= UNREGISTER =================

    fun unregisterAll(moduleId: String): CompletableFuture<Void> {

        val ids = providerOwnersById
            .filter { it.value == moduleId }
            .keys

        ids.forEach { id ->
            providersById.remove(id)
            providerOwnersById.remove(id)
        }

        val types = providerOwners
            .filter { it.value == moduleId }
            .keys

        types.forEach {
            providers.remove(it)
            providerOwners.remove(it)
        }

        return CompletableFuture.completedFuture(null)
    }

    fun unregister(type: KClass<*>): CompletableFuture<Void> {

        val id = resolveId(type).lowercase()

        providersById.remove(id)
        providerOwnersById.remove(id)

        providers.remove(type)
        providerOwners.remove(type)

        return CompletableFuture.completedFuture(null)
    }

    fun clear() {
        providersById.clear()
        providerOwnersById.clear()
        providers.clear()
        providerOwners.clear()
    }
}
