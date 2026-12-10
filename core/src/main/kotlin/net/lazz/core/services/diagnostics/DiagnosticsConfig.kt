package net.lazz.core.services.diagnostics

import net.lazz.api.diagnostics.DiagnosticServerInfo
import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.api.diagnostics.ServerEnvironment
import net.lazz.core.Core
import org.bukkit.configuration.ConfigurationSection

data class DiscordDestination(
    val id: String,
    val enabled: Boolean,
    val webhookEnv: String?,
    val webhookUrl: String?,
    val severities: Set<DiagnosticSeverity>,
    val minimumIntervalSeconds: Long,
    val maximumMessagesPerMinute: Int,
    val includeModules: Set<String>,
    val excludeModules: Set<String>,
    val includeServices: Set<String>,
    val excludeServices: Set<String>,
    val language: String?
) {
    val configured: Boolean
        get() = !resolveWebhook().isNullOrBlank()

    fun resolveWebhook(): String? {
        val fromEnv = webhookEnv?.takeIf { it.isNotBlank() }?.let { System.getenv(it) }
        return fromEnv?.takeIf { it.isNotBlank() }
            ?: webhookUrl?.takeIf { it.isNotBlank() }
    }
}

data class DiscordNotifications(
    val newIncidents: Boolean = true,
    val severityEscalation: Boolean = true,
    val resolvedIncidents: Boolean = true,
    val recovery: Boolean = true,
    val startup: Boolean = false,
    val shutdown: Boolean = false,
    val summaries: Boolean = true
)

data class DiscordRateLimit(
    val enabled: Boolean = true,
    val minimumIntervalSeconds: Long = 60,
    val maximumMessagesPerMinute: Int = 10
)

data class InGameNotificationSettings(
    val enabled: Boolean = true,
    val chat: Boolean = true,
    val actionBar: Boolean = false,
    val sound: Boolean = true,
    val soundName: String = "entity.experience_orb.pickup",
    val minimumSeverity: DiagnosticSeverity = DiagnosticSeverity.WARNING,
    val cooldownSeconds: Long = 60,
    val notifyOnLogin: Boolean = true,
    val loginSummary: Boolean = true,
    val notifyRecovery: Boolean = false,
    val summaryLimit: Int = 5
)

data class DiagnosticsConfig(
    val server: DiagnosticServerInfo,
    val enabled: Boolean = true,
    val captureMinimumSeverity: DiagnosticSeverity = DiagnosticSeverity.WARNING,
    val captureModuleLifecycle: Boolean = true,
    val captureServiceLifecycle: Boolean = true,
    val captureManagedTasks: Boolean = true,
    val captureManagedEvents: Boolean = true,
    val captureManagedCommands: Boolean = true,
    val captureManagedCallbacks: Boolean = true,
    val captureLoggerErrors: Boolean = true,
    val captureExternalLogs: Boolean = false,
    val storageEnabled: Boolean = true,
    val retentionDays: Int = 30,
    val maximumIncidents: Int = 10_000,
    val maximumStacktraceLines: Int = 80,
    val groupingEnabled: Boolean = true,
    val reopenResolved: Boolean = true,
    val summaryIntervalSeconds: Long = 300,
    val healthEnabled: Boolean = true,
    val healthDefaultIntervalSeconds: Long = 30,
    val healthDefaultTimeoutSeconds: Long = 5,
    val healthFailureThreshold: Int = 3,
    val discordEnabled: Boolean = false,
    val discordUsername: String = "LazzEngine Diagnostics",
    val discordAvatarUrl: String = "",
    val discordNotifications: DiscordNotifications = DiscordNotifications(),
    val discordRateLimit: DiscordRateLimit = DiscordRateLimit(),
    val destinations: List<DiscordDestination> = emptyList(),
    val discordMessageUpdates: Boolean = true,
    val discordUpdateIntervalSeconds: Long = 60,
    val inGame: InGameNotificationSettings = InGameNotificationSettings()
) {
    companion object {
        fun load(plugin: Core): DiagnosticsConfig {
            val yaml = plugin.fileService.getYaml("diagnostics.yml").ensureDefaults().yaml()

            val serverSection = yaml.getConfigurationSection("server")
            val server = loadServer(serverSection)

            val diagnostics = yaml.getConfigurationSection("diagnostics")
            val capture = diagnostics?.getConfigurationSection("capture")
            val storage = diagnostics?.getConfigurationSection("storage")
            val grouping = diagnostics?.getConfigurationSection("grouping")
            val health = diagnostics?.getConfigurationSection("health")
            val discord = diagnostics?.getConfigurationSection("discord")
            val discordUpdates = discord?.getConfigurationSection("message-updates")
            val notifications = diagnostics?.getConfigurationSection("notifications")
            val inGame = notifications?.getConfigurationSection("in-game")

            return DiagnosticsConfig(
                server = server,
                enabled = diagnostics?.getBoolean("enabled", true) ?: true,
                captureMinimumSeverity = severity(capture?.getString("minimum-severity"), DiagnosticSeverity.WARNING)
                    ?: DiagnosticSeverity.WARNING,
                captureModuleLifecycle = capture?.getBoolean("module-lifecycle", true) ?: true,
                captureServiceLifecycle = capture?.getBoolean("service-lifecycle", true) ?: true,
                captureManagedTasks = capture?.getBoolean("managed-tasks", true) ?: true,
                captureManagedEvents = capture?.getBoolean("managed-events", true) ?: true,
                captureManagedCommands = capture?.getBoolean("managed-commands", true) ?: true,
                captureManagedCallbacks = capture?.getBoolean("managed-callbacks", true) ?: true,
                captureLoggerErrors = capture?.getBoolean("logger-errors", true) ?: true,
                captureExternalLogs = capture?.getBoolean("external-logs", false) ?: false,
                storageEnabled = storage?.getBoolean("enabled", true) ?: true,
                retentionDays = (storage?.getInt("retention-days", 30) ?: 30).coerceIn(1, 3650),
                maximumIncidents = (storage?.getInt("maximum-incidents", 10_000) ?: 10_000)
                    .coerceIn(100, 200_000),
                maximumStacktraceLines = (storage?.getInt("maximum-stacktrace-lines", 80) ?: 80)
                    .coerceIn(10, 500),
                groupingEnabled = grouping?.getBoolean("enabled", true) ?: true,
                reopenResolved = grouping?.getBoolean("reopen-resolved", true) ?: true,
                summaryIntervalSeconds = (grouping?.getLong("summary-interval-seconds", 300) ?: 300)
                    .coerceIn(30, 86_400),
                healthEnabled = health?.getBoolean("enabled", true) ?: true,
                healthDefaultIntervalSeconds = (health?.getLong("default-interval-seconds", 30) ?: 30)
                    .coerceIn(1, 86_400),
                healthDefaultTimeoutSeconds = (health?.getLong("default-timeout-seconds", 5) ?: 5)
                    .coerceIn(1, 300),
                healthFailureThreshold = (health?.getInt("failure-threshold", 3) ?: 3).coerceIn(1, 100),
                discordEnabled = discord?.getBoolean("enabled", false) ?: false,
                discordUsername = discord?.getString("username", "LazzEngine Diagnostics")
                    ?: "LazzEngine Diagnostics",
                discordAvatarUrl = discord?.getString("avatar-url", "").orEmpty(),
                discordNotifications = loadNotifications(discord?.getConfigurationSection("notifications")),
                discordRateLimit = loadRateLimit(discord?.getConfigurationSection("rate-limit")),
                destinations = loadDestinations(discord?.getConfigurationSection("destinations")),
                discordMessageUpdates = discordUpdates?.getBoolean("enabled", true) ?: true,
                discordUpdateIntervalSeconds = (discordUpdates?.getLong("interval-seconds", 60) ?: 60)
                    .coerceIn(15, 86_400),
                inGame = loadInGame(inGame)
            )
        }

        private fun loadServer(section: ConfigurationSection?): DiagnosticServerInfo {
            fun value(path: String, env: String, fallback: String): String =
                System.getenv(env)?.takeIf { it.isNotBlank() }
                    ?: section?.getString(path)?.takeIf { it.isNotBlank() }
                    ?: fallback

            val id = value("id", "LAZZ_SERVER_ID", "lazz-local")
            val name = value("name", "LAZZ_SERVER_NAME", id)
            val network = System.getenv("LAZZ_NETWORK")?.takeIf { it.isNotBlank() }
                ?: section?.getString("network")?.takeIf { it.isNotBlank() }
            val environment = runCatching {
                ServerEnvironment.valueOf(
                    (System.getenv("LAZZ_ENVIRONMENT")?.takeIf { it.isNotBlank() }
                        ?: section?.getString("environment", "DEVELOPMENT") ?: "DEVELOPMENT")
                        .uppercase()
                )
            }.getOrDefault(ServerEnvironment.DEVELOPMENT)
            val region = System.getenv("LAZZ_REGION")?.takeIf { it.isNotBlank() }
                ?: section?.getString("region")?.takeIf { it.isNotBlank() }
            val instanceId = System.getenv("LAZZ_INSTANCE_ID")?.takeIf { it.isNotBlank() }
                ?: section?.getString("instance-id")?.takeIf { it.isNotBlank() }
            val description = section?.getString("description")?.takeIf { it.isNotBlank() }

            return DiagnosticServerInfo(
                id = IncidentSanitizer.sanitizeIdentifier(id) ?: "lazz-local",
                name = IncidentSanitizer.sanitizeIdentifier(name) ?: id,
                network = IncidentSanitizer.sanitizeIdentifier(network),
                environment = environment,
                region = IncidentSanitizer.sanitizeIdentifier(region),
                instanceId = IncidentSanitizer.sanitizeIdentifier(instanceId),
                description = IncidentSanitizer.sanitizeIdentifier(description)
            )
        }

        private fun loadInGame(section: ConfigurationSection?): InGameNotificationSettings =
            InGameNotificationSettings(
                enabled = section?.getBoolean("enabled", true) ?: true,
                chat = section?.getBoolean("chat", true) ?: true,
                actionBar = section?.getBoolean("action-bar", false) ?: false,
                sound = section?.getBoolean("sound", true) ?: true,
                soundName = section?.getString("sound-name", "entity.experience_orb.pickup")
                    ?: "entity.experience_orb.pickup",
                minimumSeverity = severity(
                    section?.getString("minimum-severity"),
                    DiagnosticSeverity.WARNING
                ) ?: DiagnosticSeverity.WARNING,
                cooldownSeconds = (section?.getLong("cooldown-seconds", 60) ?: 60)
                    .coerceIn(0, 86_400),
                notifyOnLogin = section?.getBoolean("notify-on-login", true) ?: true,
                loginSummary = section?.getBoolean("login-summary", true) ?: true,
                notifyRecovery = section?.getBoolean("recovery", false) ?: false,
                summaryLimit = (section?.getInt("summary-limit", 5) ?: 5).coerceIn(1, 20)
            )

        private fun loadNotifications(section: ConfigurationSection?): DiscordNotifications =            DiscordNotifications(
                newIncidents = section?.getBoolean("new-incidents", true) ?: true,
                severityEscalation = section?.getBoolean("severity-escalation", true) ?: true,
                resolvedIncidents = section?.getBoolean("resolved-incidents", true) ?: true,
                recovery = section?.getBoolean("recovery", true) ?: true,
                startup = section?.getBoolean("startup", false) ?: false,
                shutdown = section?.getBoolean("shutdown", false) ?: false,
                summaries = section?.getBoolean("summaries", true) ?: true
            )

        private fun loadRateLimit(section: ConfigurationSection?): DiscordRateLimit =
            DiscordRateLimit(
                enabled = section?.getBoolean("enabled", true) ?: true,
                minimumIntervalSeconds = (section?.getLong("minimum-interval-seconds", 60) ?: 60)
                    .coerceIn(0, 3_600),
                maximumMessagesPerMinute = (section?.getInt("maximum-messages-per-minute", 10) ?: 10)
                    .coerceIn(1, 120)
            )

        private fun loadDestinations(section: ConfigurationSection?): List<DiscordDestination> {
            if (section == null) return emptyList()
            return section.getKeys(false).mapNotNull { key ->
                val destination = section.getConfigurationSection(key) ?: return@mapNotNull null
                DiscordDestination(
                    id = key.lowercase(),
                    enabled = destination.getBoolean("enabled", true),
                    webhookEnv = destination.getString("webhook-env")?.takeIf { it.isNotBlank() },
                    webhookUrl = destination.getString("webhook-url")?.takeIf { it.isNotBlank() },
                    severities = destination.getStringList("severities")
                        .mapNotNull { severity(it, null) }
                        .toSet()
                        .ifEmpty { setOf(DiagnosticSeverity.ERROR, DiagnosticSeverity.CRITICAL) },
                    minimumIntervalSeconds = (destination.getLong("minimum-interval-seconds", 0) ?: 0)
                        .coerceIn(0, 3_600),
                    maximumMessagesPerMinute = (destination.getInt("maximum-messages-per-minute", 10) ?: 10)
                        .coerceIn(1, 120),
                    includeModules = destination.getStringList("modules-include")
                        .map { it.lowercase() }.toSet(),
                    excludeModules = destination.getStringList("modules-exclude")
                        .map { it.lowercase() }.toSet(),
                    includeServices = destination.getStringList("services-include")
                        .map { it.lowercase() }.toSet(),
                    excludeServices = destination.getStringList("services-exclude")
                        .map { it.lowercase() }.toSet(),
                    language = destination.getString("language")?.takeIf { it.isNotBlank() }
                )
            }
        }

        fun severity(value: String?, fallback: DiagnosticSeverity?): DiagnosticSeverity? {
            if (value.isNullOrBlank()) return fallback
            return runCatching { DiagnosticSeverity.valueOf(value.trim().uppercase()) }
                .getOrElse { fallback }
        }
    }
}
