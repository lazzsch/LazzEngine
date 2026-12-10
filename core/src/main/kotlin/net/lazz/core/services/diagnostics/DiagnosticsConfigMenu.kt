package net.lazz.core.services.diagnostics

import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.core.services.smartiventory.SmartInventorySyncRegistry
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Administrative settings for non-secret diagnostics options. Secret material (webhook
 * URLs) remains environment/config-file only. Every write is validated, clamping numeric
 * values, backing up the previous file and reloading the service.
 */
class DiagnosticsConfigMenu(private val service: DiagnosticsService) {

    private val plugin = service.plugin
    private val messages = CoreMessageResolver(plugin)
    private val settingKey = NamespacedKey(plugin, "diagnostics_setting")
    private val timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneOffset.UTC)

    private data class Setting(
        val id: String,
        val material: Material,
        val title: String,
        val value: String,
        val lore: List<String>
    )

    fun open(player: Player) {
        if (!DiagnosticsPermissions.allows(player, DiagnosticsPermissions.CONFIG)) {
            player.sendMessage(text(player, "diagnostics.no_permission", "Permission: ${DiagnosticsPermissions.CONFIG}"))
            return
        }
        val controls = messages.smartInventory(player)
        val menu = SmartInventory(
            holderName = "diagnostics_config",
            title = "Diagnostics settings",
            items = emptyList(),
            player = player,
            isPaginated = true,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("diagnostics"),
            backMenuAction = { DiagnosticsMenu(service).open(player) },
            closeName = controls.closeName,
            pageName = controls.pageName,
            prevPageName = controls.prevPageName,
            nextPageName = controls.nextPageName,
            backMenuName = controls.backMenuName,
            prevPageLore = controls.prevPageLore,
            nextPageLore = controls.nextPageLore,
            closeLore = controls.closeLore,
            backMenuLore = controls.backMenuLore
        )

        menu.setItemsProvider { settings(player).map { settingItem(player, it) } }
        menu.setItemClickHandler { _, item, _ ->
            val id = item.itemMeta?.persistentDataContainer?.get(settingKey, PersistentDataType.STRING)
                ?: return@setItemClickHandler
            if (apply(id)) {
                player.sendMessage(text(player, "diagnostics.config.saved", "Setting updated: $id"))
            } else {
                player.sendMessage(text(player, "diagnostics.config.failed", "Could not update: $id"))
            }
            menu.refresh()
            SmartInventorySyncRegistry.refresh(plugin, "diagnostics")
        }
        menu.setControlItem(SmartInventory.SlotType.RIGHT_1, {
            simple(Material.CHEST, "Discord destinations", listOf(
                "§7Secrets are never editable here.",
                "§7Configure webhook-env in diagnostics.yml.",
                "§7Destinations: §f${service.config.destinations.size}",
                "§7Enabled: §f${service.isDiscordEnabled()}",
                "§7Sent: §f${service.notificationsSent()} §7Failed: §f${service.notificationsFailed()}"
            ))
        }) {
            player.sendMessage("§7Configure Discord in §fplugins/LazzEngine/diagnostics.yml§7.")
        }
        menu.setControlItem(SmartInventory.SlotType.RIGHT_2, {
            simple(Material.BOOK, "Statistics", listOf(
                "§7Total incidents: §f${service.statistics().totalIncidents}",
                "§7Open: §f${service.statistics().openIncidents}",
                "§7Notifications sent: §f${service.notificationsSent()}",
                "§7Notifications dropped: §f${service.notificationsDropped()}",
                "§7Notifications pending: §f${service.notificationsPending()}"
            ))
        }) {
            player.sendMessage("§7Use §f/lazz diagnostics list§7 for the incident history.")
        }
        menu.setControlItem(SmartInventory.SlotType.RIGHT_3, {
            simple(Material.COMPARATOR, "Reload configuration", listOf(
                "§7Reload diagnostics.yml from disk.",
                "§7Secrets remain unchanged."
            ))
        }) {
            service.reloadConfig()
            player.sendMessage(text(player, "diagnostics.reloaded", "Configuration reloaded."))
            menu.refresh()
        }
        menu.open()
    }

    private fun settings(player: Player): List<Setting> {
        val config = service.config
        return listOf(
            Setting(
                "diagnostics-enabled", if (config.enabled) Material.EMERALD else Material.GRAY_DYE,
                "Diagnostics enabled", config.enabled.toString(),
                listOf("§7Capture and incident processing.", "§7Click to toggle.")
            ),
            Setting(
                "capture.minimum-severity", Material.YELLOW_DYE,
                "Minimum capture severity", config.captureMinimumSeverity.name,
                listOf("§7Automatic captures below this level are ignored.", "§7Click to cycle.")
            ),
            toggle("capture.module-lifecycle", config.captureModuleLifecycle, "Module lifecycle"),
            toggle("capture.service-lifecycle", config.captureServiceLifecycle, "Service lifecycle"),
            toggle("capture.managed-tasks", config.captureManagedTasks, "Managed tasks"),
            toggle("capture.managed-events", config.captureManagedEvents, "Managed events"),
            toggle("capture.managed-commands", config.captureManagedCommands, "Managed commands"),
            toggle("capture.managed-callbacks", config.captureManagedCallbacks, "Managed callbacks"),
            toggle("capture.logger-errors", config.captureLoggerErrors, "Logger throwables"),
            toggle("grouping.enabled", config.groupingEnabled, "Grouping enabled"),
            toggle("grouping.reopen-resolved", config.reopenResolved, "Reopen resolved incidents"),
            Setting(
                "grouping.summary-interval-seconds", Material.CLOCK,
                "Summary interval", "${config.summaryIntervalSeconds}s",
                listOf("§7Periodic Discord summary interval.", "§7Click to +60s (max 86400).")
            ),
            toggle("storage.enabled", config.storageEnabled, "Persistence enabled"),
            Setting(
                "storage.retention-days", Material.BOOK,
                "Retention", "${config.retentionDays} days",
                listOf("§7Click to add 1 day (1..3650).", "§7Applies to new segments/reload.")
            ),
            Setting(
                "storage.maximum-incidents", Material.BARREL,
                "Maximum incidents", config.maximumIncidents.toString(),
                listOf("§7Click to add 1000 (100..200000).")
            ),
            toggle("health.enabled", config.healthEnabled, "Health monitoring"),
            Setting(
                "health.failure-threshold", Material.HEART_OF_THE_SEA,
                "Health failure threshold", config.healthFailureThreshold.toString(),
                listOf("§7Consecutive failures before UNHEALTHY.", "§7Click to cycle 1..10.")
            ),
            toggle("notifications.in-game.enabled", config.inGame.enabled, "In-game alerts"),
            toggle("notifications.in-game.chat", config.inGame.chat, "In-game chat"),
            toggle("notifications.in-game.action-bar", config.inGame.actionBar, "In-game action bar"),
            toggle("notifications.in-game.sound", config.inGame.sound, "In-game sound"),
            Setting(
                "notifications.in-game.minimum-severity", Material.NOTE_BLOCK,
                "In-game minimum severity", config.inGame.minimumSeverity.name,
                listOf("§7Click to cycle severity.")
            ),
            Setting(
                "notifications.in-game.cooldown-seconds", Material.CLOCK,
                "In-game cooldown", "${config.inGame.cooldownSeconds}s",
                listOf("§7Click to add 15s (0..86400).")
            ),
            toggle("notifications.in-game.notify-on-login", config.inGame.notifyOnLogin, "Login summary"),
            toggle("notifications.in-game.login-summary", config.inGame.loginSummary, "Login incident list"),
            toggle("discord.enabled", config.discordEnabled, "Discord notifications"),
            Setting(
                "discord.rate-limit.minimum-interval-seconds", Material.ENDER_EYE,
                "Discord minimum interval", "${config.discordRateLimit.minimumIntervalSeconds}s",
                listOf("§7Global destination cooldown.", "§7Click to add 15s (0..3600).")
            ),
            Setting(
                "discord.destinations", Material.CHEST,
                "Discord destinations", "${config.destinations.count { it.enabled }}/${config.destinations.size}",
                listOf("§7Secrets cannot be edited in this menu.", "§7Use webhook-env in diagnostics.yml.")
            )
        )
    }

    private fun toggle(path: String, value: Boolean, title: String): Setting = Setting(
        path,
        if (value) Material.LIME_DYE else Material.GRAY_DYE,
        title,
        value.toString(),
        listOf("§7Current: §f$value", "§7Click to toggle.")
    )

    private fun settingItem(player: Player, setting: Setting): ItemStack {
        return simple(
            setting.material,
            setting.title,
            listOf("§7Value: §f${setting.value}", "") + setting.lore + listOf("", "§eClick to change.")
        ).apply {
            itemMeta?.persistentDataContainer?.set(settingKey, PersistentDataType.STRING, setting.id)
        }
    }

    private fun apply(id: String): Boolean {
        val yaml = plugin.fileService.getYaml("diagnostics.yml").ensureDefaults().yaml()
        val config = service.config
        return runCatching {
            when (id) {
                "diagnostics-enabled" -> yaml.set("diagnostics.enabled", !config.enabled)
                "capture.minimum-severity" -> yaml.set("diagnostics.capture.minimum-severity", nextSeverity(config.captureMinimumSeverity).name)
                "capture.module-lifecycle" -> yaml.set("diagnostics.capture.module-lifecycle", !config.captureModuleLifecycle)
                "capture.service-lifecycle" -> yaml.set("diagnostics.capture.service-lifecycle", !config.captureServiceLifecycle)
                "capture.managed-tasks" -> yaml.set("diagnostics.capture.managed-tasks", !config.captureManagedTasks)
                "capture.managed-events" -> yaml.set("diagnostics.capture.managed-events", !config.captureManagedEvents)
                "capture.managed-commands" -> yaml.set("diagnostics.capture.managed-commands", !config.captureManagedCommands)
                "capture.managed-callbacks" -> yaml.set("diagnostics.capture.managed-callbacks", !config.captureManagedCallbacks)
                "capture.logger-errors" -> yaml.set("diagnostics.capture.logger-errors", !config.captureLoggerErrors)
                "grouping.enabled" -> yaml.set("diagnostics.grouping.enabled", !config.groupingEnabled)
                "grouping.reopen-resolved" -> yaml.set("diagnostics.grouping.reopen-resolved", !config.reopenResolved)
                "grouping.summary-interval-seconds" -> yaml.set("diagnostics.grouping.summary-interval-seconds", (config.summaryIntervalSeconds + 60).coerceAtMost(86_400))
                "storage.enabled" -> yaml.set("diagnostics.storage.enabled", !config.storageEnabled)
                "storage.retention-days" -> yaml.set("diagnostics.storage.retention-days", (config.retentionDays + 1).coerceAtMost(3_650))
                "storage.maximum-incidents" -> yaml.set("diagnostics.storage.maximum-incidents", (config.maximumIncidents + 1_000).coerceAtMost(200_000))
                "health.enabled" -> yaml.set("diagnostics.health.enabled", !config.healthEnabled)
                "health.failure-threshold" -> yaml.set("diagnostics.health.failure-threshold", if (config.healthFailureThreshold >= 10) 1 else config.healthFailureThreshold + 1)
                "notifications.in-game.enabled" -> yaml.set("diagnostics.notifications.in-game.enabled", !config.inGame.enabled)
                "notifications.in-game.chat" -> yaml.set("diagnostics.notifications.in-game.chat", !config.inGame.chat)
                "notifications.in-game.action-bar" -> yaml.set("diagnostics.notifications.in-game.action-bar", !config.inGame.actionBar)
                "notifications.in-game.sound" -> yaml.set("diagnostics.notifications.in-game.sound", !config.inGame.sound)
                "notifications.in-game.minimum-severity" -> yaml.set("diagnostics.notifications.in-game.minimum-severity", nextSeverity(config.inGame.minimumSeverity).name)
                "notifications.in-game.cooldown-seconds" -> yaml.set("diagnostics.notifications.in-game.cooldown-seconds", (config.inGame.cooldownSeconds + 15).coerceAtMost(86_400))
                "notifications.in-game.notify-on-login" -> yaml.set("diagnostics.notifications.in-game.notify-on-login", !config.inGame.notifyOnLogin)
                "notifications.in-game.login-summary" -> yaml.set("diagnostics.notifications.in-game.login-summary", !config.inGame.loginSummary)
                "discord.enabled" -> yaml.set("diagnostics.discord.enabled", !config.discordEnabled)
                "discord.rate-limit.minimum-interval-seconds" -> yaml.set("diagnostics.discord.rate-limit.minimum-interval-seconds", (config.discordRateLimit.minimumIntervalSeconds + 15).coerceAtMost(3_600))
                "discord.destinations" -> return false
                else -> return false
            }
            backup()
            plugin.fileService.getYaml("diagnostics.yml").save()
            service.reloadConfig()
            true
        }.getOrDefault(false)
    }

    private fun nextSeverity(current: DiagnosticSeverity): DiagnosticSeverity {
        val values = DiagnosticSeverity.entries
        return values[(values.indexOf(current) + 1) % values.size]
    }

    private fun backup() {
        val file = File(plugin.dataFolder, "diagnostics.yml")
        if (!file.exists()) return
        runCatching { file.copyTo(File(plugin.dataFolder, "diagnostics.yml.bak"), overwrite = true) }
    }

    private fun simple(material: Material, name: String, lore: List<String>): ItemStack =
        ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName("§f$name")
            meta.lore = lore
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES)
            itemMeta = meta
        }

    private fun text(player: Player, key: String, fallback: String): String {
        val value = messages.get(player, key)
        return if (value.startsWith("§cMissing:")) fallback else value
    }
}
