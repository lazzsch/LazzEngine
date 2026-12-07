package net.lazz.core.services.database

import net.lazz.core.Core
import net.lazz.core.annotation.*
import net.lazz.core.services.database.config.*
import net.lazz.core.services.database.driver.*
import net.lazz.core.services.file.FileObject
import net.lazz.core.services.file.FileService
import net.lazz.core.services.log.ServiceLogger
import net.lazz.core.services.task.TaskService
import net.lazz.core.services.user.repository.adapter.DataCollection
import org.bukkit.configuration.file.YamlConfiguration

@Service
@DependsOn(FileService::class, TaskService::class)
class DatabaseService(
    private val core: Core,
    private val fileService: FileService,
    private val taskService: TaskService
): net.lazz.api.service.DatabaseServiceApi {

    // ================= LOG =================
    val log = ServiceLogger(core.logService, "DatabaseService")

    // ================= CONFIG =================
    private lateinit var config: FileObject<YamlConfiguration>
    private lateinit var configModel: DatabaseConfig

    // ================= DRIVER =================
    private lateinit var driver: DatabaseDriver
    lateinit var databaseType: DatabaseType
        private set

    // ================= TYPE HELPERS =================
    override fun isMongo() = databaseType == DatabaseType.MONGO
    override fun isMysql() = databaseType == DatabaseType.MYSQL
    override fun isFile() = databaseType == DatabaseType.FILE
    override fun isMemory() = databaseType == DatabaseType.MEMORY

    override fun supportsMultiServer(): Boolean = configModel.multiServer && (isMongo() || isMysql())

    fun getConfig(): DatabaseConfig = configModel

    // ================= ENABLE =================
    @OnEnable
    fun onEnable() {
        config = fileService.getYaml("database.yml").ensureDefaults()

        val rawType = config.getString("database.type")

        databaseType = try {
            DatabaseType.valueOf(rawType.uppercase())
        } catch (_: Exception) {
            log.error("Invalid database type '$rawType', defaulting to FILE")
            DatabaseType.FILE
        }

        configModel = loadConfigModel()

        driver = DatabaseDriverFactory.create(core, this, taskService, configModel)

        log.debug("Initializing driver...")
        driver.connect()

        if (!driver.isConnected()) {
            log.error("Database connection failed")
            core.onDisable()
            return
        }

        log.info("Connected using ${databaseType.name}")
        log.debug("Driver: ${driver::class.simpleName}")

        if (!supportsMultiServer()) {
            when {
                isFile() -> log.info("Running in SINGLE-SERVER mode FILE")
                isMemory() -> log.info("Running in SINGLE-SERVER mode MEMORY")
                else -> log.info("Multi-server disabled via config")
            }
        }
    }

    @OnDisable
    fun onDisable() {
        if (::driver.isInitialized) {
            driver.disconnect()
        }
    }

    // ================= CONFIG LOAD =================
    private fun loadConfigModel(): DatabaseConfig {
        return DatabaseConfig(
            type = databaseType.name.lowercase(),
            multiServer = config.getBoolean("database.multi-server"),
            collections = CollectionsConfig(
                global = config.getString("database.collections.global"),
                server = config.getString("database.collections.server")
            ),
            mongo = MongoConfig(
                uri = config.getString("database.mongo.uri"),
                database = config.getString("database.mongo.database")
            ),
            mysql = MysqlConfig(
                url = config.getString("database.mysql.url"),
                user = config.getString("database.mysql.user"),
                password = config.getString("database.mysql.password")
            ),
            file = FileConfig(
                path = config.getString("database.file.path")
            )
        )
    }

    // ================= ACCESS =================
    override fun isAvailable(): Boolean = ::driver.isInitialized && driver.isConnected()

    override fun typeName(): String = databaseType.name.lowercase()

    fun getInternalCollection(name: String): DataCollection {
        return driver.getCollection(name) as DataCollection
    }

    override fun getCollection(name: String): net.lazz.api.service.DataCollectionApi =
        net.lazz.core.api.ApiDataCollectionAdapter(getInternalCollection(name))

    override fun createDocument(initialValues: Map<String, Any?>): net.lazz.api.service.DataDocumentApi =
        net.lazz.core.api.ApiDataDocumentAdapter(
            net.lazz.core.services.user.repository.adapter.map.MapDocumentAdapter(initialValues.toMutableMap())
        )
}
