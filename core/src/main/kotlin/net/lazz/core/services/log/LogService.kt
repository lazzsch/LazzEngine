package net.lazz.core.services.log

import net.lazz.core.Core
import net.lazz.core.annotation.Service
import net.lazz.core.services.smartiventory.SmartInventorySyncRegistry
import java.util.concurrent.ConcurrentHashMap

@Service
class LogService(val plugin: Core) : net.lazz.api.service.LogServiceApi {

    // Agora guardamos um objeto com as duas opções por serviço
    private val channelSettings = ConcurrentHashMap<String, ChannelConfig>()

    data class ChannelConfig(var verbose: Boolean, var debug: Boolean)

    private fun normalizeKey(prefix: String): String {
        return prefix.lowercase().replace("[", "").replace("]", "").trim()
    }

    fun load() {
        val config = plugin.getCoreConfig()
        channelSettings.clear()

        config.getConfigurationSection("log-settings")?.getKeys(false)?.forEach { key ->
            val verbose = config.getBoolean("log-settings.$key.verbose", true)
            val debug = config.getBoolean("log-settings.$key.debug", false)
            channelSettings[key.lowercase()] = ChannelConfig(verbose, debug)
        }
    }

    fun getChannel(prefix: String): ChannelConfig {
        return getOrRegister(prefix)
    }

    private fun getOrRegister(prefix: String): ChannelConfig {
        val key = normalizeKey(prefix)

        if (!plugin.isConfigReady()) {
            return channelSettings.getOrPut(key) {
                ChannelConfig(verbose = true, debug = false)
            }
        }

        val config = plugin.getCoreConfig()

        return channelSettings.getOrPut(key) {

            if (!config.contains("log-settings.$key")) {
                config.set("log-settings.$key.verbose", true)
                config.set("log-settings.$key.debug", false)
                plugin.saveConfig()
                ChannelConfig(verbose = true, debug = false)
            } else {
                val v = config.getBoolean("log-settings.$key.verbose")
                val d = config.getBoolean("log-settings.$key.debug")
                ChannelConfig(v, d)
            }
        }
    }

    fun toggleVerbose(prefix: String): Boolean {
        val settings = getOrRegister(prefix)
        settings.verbose = !settings.verbose

        val key = normalizeKey(prefix)
        plugin.getCoreConfig().set("log-settings.$key.verbose", settings.verbose)
        plugin.saveConfig()
        SmartInventorySyncRegistry.refresh(plugin, "services")
        return settings.verbose
    }

    fun toggleDebug(prefix: String): Boolean {
        val settings = getOrRegister(prefix)
        settings.debug = !settings.debug

        val key = normalizeKey(prefix)
        plugin.getCoreConfig().set("log-settings.$key.debug", settings.debug)
        plugin.saveConfig()
        SmartInventorySyncRegistry.refresh(plugin, "services")
        return settings.debug
    }

    override fun info(prefix: String, msg: String) {
        if (getOrRegister(prefix).verbose) {
            plugin.logger.info("[$prefix] $msg")
        }
    }

    override fun debug(prefix: String, msg: String) {
        if (getOrRegister(prefix).debug) {
            plugin.logger.warning("[DEBUG] [$prefix] $msg")
        }
    }

    override fun error(prefix: String, msg: String) {
        plugin.logger.severe("[$prefix] $msg")
    }

    fun error(prefix: String, msg: String, throwable: Throwable?, moduleId: String? = null) {
        plugin.logger.severe("[$prefix] $msg: ${throwable?.message ?: "no message"}")
        if (throwable == null && moduleId == null) return
        plugin.captureDiagnostic(
            severity = net.lazz.api.diagnostics.DiagnosticSeverity.ERROR,
            message = msg,
            throwable = throwable,
            moduleId = moduleId,
            service = if (moduleId == null) prefix else null,
            category = if (moduleId == null) "service-log" else "module-log"
        )
    }

    fun warn(prefix: String, msg: String, throwable: Throwable?, moduleId: String? = null) {
        plugin.logger.warning("[$prefix] $msg: ${throwable?.message ?: "no message"}")
        if (throwable == null && moduleId == null) return
        plugin.captureDiagnostic(
            severity = net.lazz.api.diagnostics.DiagnosticSeverity.WARNING,
            message = msg,
            throwable = throwable,
            moduleId = moduleId,
            service = if (moduleId == null) prefix else null,
            category = "degraded"
        )
    }

    override fun warn(prefix: String, msg: String) {
        plugin.logger.warning("[$prefix] $msg")
    }

    fun severe(prefix: String, msg: String) {
        plugin.logger.severe("[$prefix] $msg")
    }

    fun getAllChannels(): Map<String, ChannelConfig> = channelSettings
}
