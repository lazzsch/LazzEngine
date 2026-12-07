package net.lazz.core.services.user

import net.lazz.core.services.language.LanguageService
import net.lazz.core.services.module.service.userdata.UserData
import net.lazz.core.services.user.domain.UserProfile
import net.lazz.core.services.user.domain.UserSettings
import org.bukkit.Bukkit
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass

class User(

    var uuid: UUID,

    val databaseId: String? = null,

    // ================= CORE =================
    private val profile: UserProfile,
    private val settings: UserSettings,

    val serverDatabaseId: String? = null

) {

    val globalDatabaseId: String?
        get() = databaseId

    // ================= SERVICES =================
    private lateinit var languageService: LanguageService

    fun injectLanguageService(service: LanguageService) {
        this.languageService = service
    }

    // ================= STATE =================
    @Volatile
    var loaded: Boolean = false
        private set

    private val data: MutableMap<String, Any> = ConcurrentHashMap()

    // ================= INTERNAL =================

    private fun resolveId(type: KClass<*>): String {
        val annotation = type.java.getAnnotation(UserData::class.java)
        return annotation?.id
            ?.ifEmpty { type.simpleName!!.lowercase() }
            ?: type.simpleName!!.lowercase()
    }

    // ================= GENERIC =================

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> get(type: KClass<T>): T? {
        val id = resolveId(type)
        return data[id] as? T
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> get(id: String): T? {
        return data[id.lowercase()] as? T
    }

    fun <T : Any> set(type: KClass<T>, value: T) {
        val id = resolveId(type)
        data[id] = value
    }

    fun set(id: String, value: Any) {
        data[id.lowercase()] = value
    }

    fun <T : Any> has(type: KClass<T>): Boolean {
        val id = resolveId(type)
        return data.containsKey(id)
    }

    fun has(id: String): Boolean {
        return data.containsKey(id.lowercase())
    }

    fun <T : Any> remove(type: KClass<T>) {
        val id = resolveId(type)
        data.remove(id)
    }

    fun remove(id: String) {
        data.remove(id.lowercase())
    }

    fun getAllData(): Map<KClass<*>, Any> {
        return data.mapKeys {
            object : KClass<Any> by Any::class {} // placeholder
        }
    }

    fun getAllDataById(): Map<String, Any> = data

    // ================= PROFILE =================

    fun profile(): UserProfile = profile

    fun getName(): String = profile.getName()

    fun setName(name: String) {
        profile.setName(name)
    }

    // ================= SETTINGS =================

    fun getLanguage(): String {
        return settings.getLanguage()
    }

    fun setLanguage(language: String) {
        settings.setLanguage(language)
    }

    fun isLanguageDefined(): Boolean {
        return settings.isLanguageDefined()
    }

    fun isChatEnabled(): Boolean = settings.isChatEnabled()

    fun setChatEnabled(value: Boolean) {
        settings.setChatEnabled(value)
    }

    // ================= LANGUAGE =================

    fun getMessage(
        moduleId: String,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String {

        if (!::languageService.isInitialized) {
            return "§cLanguageService not injected"
        }

        return languageService.getMessage(moduleId, getLanguage(), key, *placeholders)
    }

    fun getMessageList(
        moduleId: String,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): List<String> {

        if (!::languageService.isInitialized) {
            return listOf("§cLanguageService not injected")
        }

        return languageService.getMessageList(moduleId, getLanguage(), key, *placeholders)
    }

    // ================= SEND =================

    fun msg(
        moduleId: String,
        key: String,
        vararg placeholders: Pair<String, Any>
    ) {
        val player = Bukkit.getPlayer(uuid) ?: return
        player.sendMessage(getMessage(moduleId, key, *placeholders))
    }

    fun msgList(
        moduleId: String,
        key: String,
        vararg placeholders: Pair<String, Any>
    ) {
        val player = Bukkit.getPlayer(uuid) ?: return
        getMessageList(moduleId, key, *placeholders).forEach(player::sendMessage)
    }

    // ================= CORE SHORTCUT =================

    fun coreGetMsg(
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String =
        getMessage("core", key, *placeholders)

    fun coreGetMsgList(
        key: String,
        vararg placeholders: Pair<String, Any>
    ): List<String> =
        getMessageList("core", key, *placeholders)

    fun coreSend(
        key: String,
        vararg placeholders: Pair<String, Any>
    ) =
        msg("core", key, *placeholders)

    fun coreSendList(
        key: String,
        vararg placeholders: Pair<String, Any>
    ) =
        msgList("core", key, *placeholders)

    // ================= UUID CONTROL =================

    fun updateUuid(newUuid: UUID) {
        this.uuid = newUuid
    }

    // ================= SAFE ACCESS =================

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getOrPut(type: KClass<T>, supplier: () -> T): T {
        val id = resolveId(type)
        return data.computeIfAbsent(id) { supplier() } as T
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getOrThrow(type: KClass<T>): T {
        val id = resolveId(type)
        return data[id] as? T
            ?: throw IllegalStateException("Data '${type.simpleName}' not loaded for user $uuid")
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getOrThrow(id: String): T {
        return data[id.lowercase()] as? T
            ?: throw IllegalStateException("Data '$id' not loaded for user $uuid")
    }

    // ================= REIFIED =================

    inline fun <reified T : Any> get(): T? =
        get(T::class)

    inline fun <reified T : Any> set(value: T) =
        set(T::class, value)

    inline fun <reified T : Any> has(): Boolean =
        has(T::class)

    inline fun <reified T : Any> remove() =
        remove(T::class)

    inline fun <reified T : Any> getOrPut(noinline supplier: () -> T): T =
        getOrPut(T::class, supplier)

    inline fun <reified T : Any> getOrThrow(): T =
        getOrThrow(T::class)

    // ================= LOAD =================

    fun markLoaded() {
        loaded = true
    }

    fun markUnloaded() {
        loaded = false
    }
}
