package net.lazz.api.service

import org.bukkit.configuration.file.YamlConfiguration
import com.google.gson.JsonObject
import java.util.UUID
import org.bukkit.entity.Player
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import java.util.concurrent.CompletionStage

/**
 * Public read/write contract for a module config file. The engine still owns the
 * concrete FileObject/ml implementation.
 */
interface FileObjectApi {
    fun get(): Any
    fun reload(): FileObjectApi
    fun save(): FileObjectApi
    fun ensureDefaults(force: Boolean = false): FileObjectApi
    fun yaml(): YamlConfiguration
    fun json(): JsonObject
    fun getString(path: String): String
    fun getInt(path: String): Int
    fun getBoolean(path: String): Boolean
    fun set(path: String, value: Any?): FileObjectApi
    fun invalidate()
}

interface FileServiceApi {
    fun getYaml(path: String): FileObjectApi
    fun getJson(path: String): FileObjectApi
    fun unloadFolderSafe(path: String)
    fun unloadFolderNoSave(path: String)
}

interface UserApi {
    val uuid: UUID
    val loaded: Boolean

    fun getName(): String
    fun getLanguage(): String
    fun setLanguage(language: String)
    fun <T : Any> get(id: String): T?
    fun set(id: String, value: Any)
    fun has(id: String): Boolean
    fun remove(id: String)
    fun coreGetMsg(key: String, vararg placeholders: Pair<String, Any>): String
}

interface UserServiceApi {
    fun get(uuid: UUID): UserApi?
    fun getLoaded(uuid: UUID): UserApi?
    fun getAll(): Collection<UserApi>
    fun getLanguage(uuid: UUID): String
}

/** Owner-scoped user data provider implemented entirely against public contracts. */
interface UserDataProviderApi<T : Any> {
    fun load(uuid: UUID, global: DataDocumentApi, server: DataDocumentApi): T
    fun save(user: UserApi, data: T, global: DataDocumentApi, server: DataDocumentApi)
}

interface TaskServiceApi {
    fun runSync(name: String, profile: Boolean = true, task: () -> Unit)
    fun runSyncLater(name: String, delayTicks: Long, profile: Boolean = true, task: () -> Unit)
    fun runTimerSync(name: String, delayTicks: Long, periodTicks: Long, profile: Boolean = true, task: () -> Unit)
    fun runAsync(name: String, profile: Boolean = true, task: () -> Unit)
    fun runAsyncLater(name: String, delay: kotlin.time.Duration, profile: Boolean = true, task: () -> Unit)
    fun runTimerAsync(name: String, interval: kotlin.time.Duration, profile: Boolean = true, task: () -> Unit)
    fun cancel(name: String)
}

interface LanguageServiceApi {
    val defaultLanguage: String
    fun getMessage(moduleId: String, lang: String, key: String, vararg placeholders: Pair<String, Any>): String
    fun getMessageList(moduleId: String, lang: String, key: String, vararg placeholders: Pair<String, Any>): List<String>
    fun reloadModule(moduleId: String)
    fun unloadModule(moduleId: String)
}

interface DatabaseServiceApi {
    fun isAvailable(): Boolean
    fun typeName(): String
    fun supportsMultiServer(): Boolean
    fun isMongo(): Boolean
    fun isMysql(): Boolean
    fun isFile(): Boolean
    fun isMemory(): Boolean
    fun getCollection(name: String): DataCollectionApi
    fun createDocument(initialValues: Map<String, Any?> = emptyMap()): DataDocumentApi
}

/** Operations supported by the Core's FILE, MEMORY, MongoDB, and MySQL providers. */
interface DataCollectionApi {
    fun find(id: String): DataDocumentApi?
    fun findBy(field: String, value: Any): DataDocumentApi?
    fun insert(id: String, document: DataDocumentApi)
    fun update(id: String, document: DataDocumentApi)
    fun updateById(id: String, document: DataDocumentApi)
    fun invalidate(id: String)
}

interface DataDocumentApi {
    fun get(key: String): Any?
    fun getString(key: String): String?
    fun getInt(key: String): Int?
    fun getLong(key: String): Long?
    fun getDouble(key: String): Double?
    fun getBoolean(key: String): Boolean?
    fun getMap(key: String): Map<String, Any?>?
    fun getList(key: String): List<Any?>?
    fun set(key: String, value: Any?)
    fun contains(key: String): Boolean
    fun remove(key: String)
    fun toMap(): Map<String, Any?>
    fun getObjectId(key: String): String?
}

interface LogServiceApi {
    fun info(prefix: String, message: String)
    fun debug(prefix: String, message: String)
    fun warn(prefix: String, message: String)
    fun error(prefix: String, message: String)
}

interface GeoIPServiceApi {
    fun getLanguageByIP(ip: String, default: String): String
}

interface RestartServiceApi {
    fun isRestarting(): Boolean
    fun isJoinBlocked(): Boolean
    fun isAutoRestartEnabled(): Boolean
    fun getNextScheduledRestart(): java.time.LocalDateTime?
}

enum class SmartInventorySlotApi { LEFT_3, LEFT_2, LEFT_1, LEFT, CENTER, RIGHT, RIGHT_1, RIGHT_2, RIGHT_3 }

interface SmartInventoryApi : AutoCloseable {
    fun setItemsProvider(provider: () -> List<ItemStack>)
    fun setCustomItem(slot: Int, item: ItemStack, action: ((InventoryClickEvent) -> Unit)? = null)
    fun setItemClickHandler(handler: (InventoryClickEvent, ItemStack, Int) -> Unit)
    fun setControlItem(slot: SmartInventorySlotApi, item: ItemStack, action: (InventoryClickEvent) -> Unit)
    fun refresh()
    fun updateItem(slot: Int, item: ItemStack)
    fun updateControlItem(slot: SmartInventorySlotApi, item: ItemStack)
    fun currentPage(): Int
    fun runLoadingProcess(
        loadingDuration: Long = 20,
        resultDuration: Long = 10,
        task: () -> CompletionStage<*>,
        onComplete: (Any?, Boolean) -> Unit = { _, _ -> }
    )
    fun animateLoading(duration: Long = 20)
    fun animateResult(success: Boolean, duration: Long = 10)
    fun open()
    fun isViewing(): Boolean
    fun refreshIfViewing(): Boolean
    fun inventory(): Inventory
}

interface SmartInventoryServiceApi {
    fun create(
        ownerId: String,
        holderName: String,
        title: String,
        player: Player,
        items: List<ItemStack> = emptyList(),
        paginated: Boolean = false,
        rows: Int = 6,
        syncChannels: Set<String> = emptySet()
    ): SmartInventoryApi
}

interface ModuleServiceApi {
    fun isEnabled(id: String): Boolean
    fun isLoaded(id: String): Boolean
    fun healthReport(): String
}
