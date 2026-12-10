package net.lazz.core

import dev.jorel.commandapi.CommandAPI
import dev.jorel.commandapi.CommandAPIPaperConfig
import com.github.retrooper.packetevents.PacketEvents
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder
import net.lazz.api.LazzEngine
import net.lazz.api.ModuleManager
import net.lazz.core.api.ApiServiceRegistry
import net.lazz.core.registry.ServiceRegistry
import net.lazz.core.container.ServiceContainer
import net.lazz.core.scanner.ServiceScanner
import net.lazz.core.services.file.FileObject
import net.lazz.core.services.file.FileService
import net.lazz.core.services.log.LogService
import net.lazz.core.services.diagnostics.DiagnosticsService
import net.lazz.core.services.diagnostics.FallbackDiagnostics
import net.lazz.core.services.diagnostics.ScopedDiagnostics
import net.lazz.core.services.module.ModuleService as ModuleManagerService
import net.lazz.core.services.user.UserService
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.plugin.java.JavaPlugin
import java.io.File

enum class CoreState {
    STARTING, RUNNING, STOPPING, STOPPED
}

class Core : JavaPlugin(), LazzEngine {

    @Volatile var state = CoreState.STARTING
        private set

    lateinit var services: ServiceRegistry private set
    lateinit var container: ServiceContainer private set
    private lateinit var scanner: ServiceScanner

    lateinit var fileService: FileService private set
    lateinit var logService: LogService private set

    private lateinit var config: FileObject<YamlConfiguration>
    private val modulePrefix = "[Core]"
    private var debugLogs = false
    @Volatile
    private var packetEventsReady = false

    // ================= PUBLIC API =================

    override val plugin: JavaPlugin
        get() = this

    override val dataDirectory: File
        get() = super.getDataFolder()

    override fun <T : Any> serviceOrNull(type: kotlin.reflect.KClass<T>): T? {
        return services.getOrNull(type)
    }

    override fun <T : Any> requireService(type: kotlin.reflect.KClass<T>): T {
        return services.get(type)
    }

    override fun modules(): ModuleManager {
        return services.get<ModuleManager>()
    }

    // ================= DIAGNOSTICS =================

    fun diagnosticsOrNull(): DiagnosticsService? {
        if (!::services.isInitialized) return null
        return services.getOrNull(DiagnosticsService::class)
    }

    fun diagnosticsScope(
        moduleId: String,
        moduleVersion: String?,
        track: (String, AutoCloseable) -> Unit
    ): net.lazz.api.diagnostics.DiagnosticsApi {
        val service = diagnosticsOrNull()
        return if (service != null) {
            ScopedDiagnostics(service, moduleId, moduleVersion, track)
        } else {
            FallbackDiagnostics(
                log = { message, failure ->
                    runCatching {
                        logger.warning("[Diagnostics fallback] $message" +
                            (failure?.message?.let { ": $it" } ?: ""))
                    }
                },
                server = {
                    net.lazz.api.diagnostics.DiagnosticServerInfo(
                        id = "lazz-unavailable",
                        name = "LazzEngine (diagnostics unavailable)",
                        environment = net.lazz.api.diagnostics.ServerEnvironment.DEVELOPMENT
                    )
                }
            )
        }
    }

    fun captureDiagnostic(
        severity: net.lazz.api.diagnostics.DiagnosticSeverity,
        message: String,
        throwable: Throwable? = null,
        moduleId: String? = null,
        service: String? = null,
        operation: String? = null,
        category: String? = null,
        attributes: Map<String, Any?> = emptyMap()
    ): net.lazz.api.diagnostics.DiagnosticSnapshot? {
        return runCatching {
            diagnosticsOrNull()?.capture(
                severity = severity,
                message = message,
                throwable = throwable,
                attributes = attributes,
                category = category,
                moduleId = moduleId,
                service = service,
                operation = operation
            )
        }.getOrNull()
    }

    // ================= LOG =================

    fun logCore(msg: String, prefix: String = modulePrefix) {
        logger.info("$prefix $msg")
    }

    fun error(msg: String, prefix: String = modulePrefix) {
        logger.severe("$prefix $msg")
    }

    fun debug(msg: String) {
        if (debugLogs) logger.info("[DEBUG] $msg")
    }

    // ================= CONFIG =================

    private fun loadDebugSettings() {
        debugLogs = config.yaml().getBoolean("core-debug", false)
    }

    private fun loadLogSettings() {
        logService.load()
    }

    fun isDebug(): Boolean = debugLogs

    fun setDebug(enabled: Boolean) {
        debugLogs = enabled
        getCoreConfig().set("core-debug", enabled)
        saveConfig()
    }

    fun toggleDebug(): Boolean {
        val enabled = !debugLogs
        setDebug(enabled)
        return enabled
    }

    fun getCoreConfig(): YamlConfiguration = config.yaml()

    override fun saveConfig() {
        if (isEnabled && state == CoreState.RUNNING) {
            config.saveAsync()
        } else {
            config.save()
        }
    }

    fun isConfigReady(): Boolean = ::config.isInitialized

    fun hasPacketEvents(): Boolean = packetEventsReady

    // ================= LOAD =================

    override fun onLoad() {
        services = ServiceRegistry
        container = ServiceContainer(services)

        services.register(Core::class, this)
        services.register(JavaPlugin::class, this)
        services.register(ServiceRegistry::class, services)
        services.register(ServiceContainer::class, container)
        ApiServiceRegistry.registerEngine(this)

        bootstrapFileService()

        config = fileService.getYaml("config.yml")
        config.ensureDefaults()

        bootstrapLogService()

        fileService.of("messages").init("pt_br.json", "en_us.json")

        loadDebugSettings()
        loadLogSettings()

        CommandAPI.onLoad(
            CommandAPIPaperConfig(this)
                .verboseOutput(isDebug())
                .fallbackToLatestNMS(true)
                .setNamespace("lazzengine")
        )

        scanner = ServiceScanner(this, services, container)
        scanner.scan()

        ApiServiceRegistry.registerAdapters(
            plugin = this,
            fileService = fileService,
            userService = services.get<UserService>(),
            manager = services.get<ModuleManagerService>()
        )
    }

    // ================= ENABLE =================

    override fun onEnable() {
        logCore("Starting LazzEngine...")
        bootstrapPacketEvents()
        CommandAPI.onEnable()
        state = CoreState.STARTING

        if (packetEventsReady) {
            runCatching {
                PacketEvents.getAPI().init()
            }.onFailure { ex ->
                error("Error initializing PacketEvents: ${ex.message}", "[Bootstrap]")
                ex.printStackTrace()
            }
        }

        try {
            scanner.enableAll()
            state = CoreState.RUNNING
            logCore("LazzEngine started successfully.")
        } catch (ex: Exception) {
            error("Error starting Core: ${ex.message}")
            ex.printStackTrace()
            captureDiagnostic(
                severity = net.lazz.api.diagnostics.DiagnosticSeverity.CRITICAL,
                message = "Core startup failed",
                throwable = ex,
                service = "Core",
                operation = "onEnable",
                category = "core-startup"
            )
            state = CoreState.STOPPED
            server.pluginManager.disablePlugin(this)
        }
    }

    // ================= DISABLE =================

    override fun onDisable() {
        if (state == CoreState.STOPPING || state == CoreState.STOPPED) return

        state = CoreState.STOPPING

        try {
            scanner.shutdown()

            if (packetEventsReady) {
                runCatching {
                    PacketEvents.getAPI().terminate()
                }.onFailure { ex ->
                    error("Error terminating PacketEvents: ${ex.message}", "[Bootstrap]")
                    ex.printStackTrace()
                }
                packetEventsReady = false
            }

            CommandAPI.onDisable()
        } catch (ex: Exception) {
            error("Error in shutdown: ${ex.message}")
        }

        services.clear()
        state = CoreState.STOPPED

        logCore("LazzEngine successfully shut down.")
    }

    // ================= BOOTSTRAP =================

    private fun bootstrapLogService() {
        logService = LogService(this)
        services.register(LogService::class, logService)
        services.register(net.lazz.api.service.LogServiceApi::class, logService)
        logCore("LogService registered.", "[Bootstrap]")
    }

    private fun bootstrapFileService() {
        fileService = FileService(this)
        services.register(FileService::class, fileService)
        logCore("FileService registered.", "[Bootstrap]")
    }

    private fun bootstrapPacketEvents() {
        if (packetEventsReady) {
            return
        }

        if (server.pluginManager.getPlugin("PacketEvents") == null) {
            logger.warning("[Bootstrap] PacketEvents not found. NPC integrations will remain disabled.")
            return
        }

        try {
            PacketEvents.setAPI(SpigotPacketEventsBuilder.build(this))
            PacketEvents.getAPI().load()
            packetEventsReady = true
            logCore("PacketEvents API registered.", "[Bootstrap]")
        } catch (ex: Exception) {
            packetEventsReady = false
            error("Error bootstrapping PacketEvents: ${ex.message}", "[Bootstrap]")
            ex.printStackTrace()
        }
    }

    // Registra eventos
    fun registerEvents(vararg listeners: Listener) {
        listeners.forEach { listener -> server.pluginManager.registerEvents(listener, this) }
    }

    // Desregistra eventos
    fun unregisterEvents(vararg listeners: Listener) {
        listeners.forEach { listener -> HandlerList.unregisterAll(listener) }
    }
}
