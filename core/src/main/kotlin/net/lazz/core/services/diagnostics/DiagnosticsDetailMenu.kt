package net.lazz.core.services.diagnostics

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.core.services.smartiventory.SmartInventorySyncRegistry
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.meta.ItemMeta
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class DiagnosticsDetailMenu(private val service: DiagnosticsService) {

    private val plugin = service.plugin
    private val messages = CoreMessageResolver(plugin)
    private val timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneOffset.UTC)

    fun open(player: Player, incidentId: String) {
        if (!DiagnosticsPermissions.allows(player, DiagnosticsPermissions.DETAILS)) {
            player.sendMessage(text(player, "diagnostics.no_permission", "Permission: ${DiagnosticsPermissions.DETAILS}"))
            return
        }
        val incident = service.incident(incidentId) ?: run {
            player.sendMessage(text(player, "diagnostics.not_found", "Incident '$incidentId' was not found."))
            return
        }
        val controls = messages.smartInventory(player)
        val menu = SmartInventory(
            holderName = "diagnostics_detail",
            title = text(player, "diagnostics.detail.title", "Incident ${incident.shortId}"),
            items = emptyList(),
            player = player,
            isPaginated = false,
            rows = 6,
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

        menu.setCustomItem(4, { headerItem(incident) })
        menu.setCustomItem(11, { actionItem("Acknowledge", Material.LIME_DYE, listOf("§7Mark the incident as acknowledged.")) }) {
            apply(player, incidentId, "acknowledged") {
                service.acknowledge(incidentId, player.name, "acknowledged from menu")
            }
        }
        menu.setCustomItem(12, { actionItem("Investigate", Material.SPYGLASS, listOf("§7Move the incident to investigating.")) }) {
            apply(player, incidentId, "investigating") {
                service.investigate(incidentId, player.name, "investigating from menu")
            }
        }
        menu.setCustomItem(13, { actionItem("Resolve", Material.EMERALD, listOf("§7Mark the incident resolved.", "§8Administrative state only; health is independent.")) }) {
            apply(player, incidentId, "resolved") {
                service.resolve(incidentId, player.name, "resolved from menu")
            }
        }
        menu.setCustomItem(14, { actionItem("Suppress notifications", Material.GRAY_DYE, listOf("§7Suppress external notifications for 30 minutes.")) }) {
            apply(player, incidentId, "suppressed") {
                service.suppress(incidentId, player.name, "suppressed from menu", Duration.ofMinutes(30))
            }
        }
        menu.setCustomItem(15, { actionItem("Reopen", Material.RED_DYE, listOf("§7Reopen the incident for follow-up.")) }) {
            apply(player, incidentId, "reopened") {
                service.reopen(incidentId, player.name, "reopened from menu")
            }
        }
        menu.setCustomItem(21, { actionItem("Copy stack trace to chat", Material.PAPER, listOf("§7Sends the sanitized stack trace in chat.")) }) {
            incident.stackTrace?.lineSequence()?.take(30)?.forEach { line -> player.sendMessage("§8$line") }
                ?: player.sendMessage(text(player, "diagnostics.detail.no_stack", "No stack trace available."))
        }
        menu.setCustomItem(22, { actionItem("Show causes", Material.BOOK, listOf("§7Shows sanitized cause chain.")) }) {
            if (incident.causeChain.isEmpty()) {
                player.sendMessage(text(player, "diagnostics.detail.no_causes", "No cause chain available."))
            } else {
                incident.causeChain.forEach { player.sendMessage("§7- §f$it") }
            }
        }
        menu.setCustomItem(23, { actionItem("Export report", Material.WRITABLE_BOOK, listOf("§7Write a sanitized report to diagnostics/exports.")) }) {
            if (!DiagnosticsPermissions.allows(player, DiagnosticsPermissions.EXPORT)) {
                player.sendMessage(text(player, "diagnostics.no_permission", "Permission: ${DiagnosticsPermissions.EXPORT}"))
                return@setCustomItem
            }
            val report = service.exportReport(incidentId)
            if (report == null) {
                player.sendMessage(text(player, "diagnostics.not_found", "Incident '$incidentId' was not found."))
                return@setCustomItem
            }
            val directory = File(plugin.dataFolder, "diagnostics/exports").apply { mkdirs() }
            val file = File(directory, "incident-${incident.shortId}.txt")
            file.writeText(report, Charsets.UTF_8)
            player.sendMessage(text(player, "diagnostics.export.success", "Exported to ${file.absolutePath}"))
        }
        menu.setCustomItem(24, { actionItem("Resend Discord", Material.ENDER_EYE, listOf("§7Queue a new notification for this incident.")) }) {
            if (!DiagnosticsPermissions.allows(player, DiagnosticsPermissions.DISCORD)) {
                player.sendMessage(text(player, "diagnostics.no_permission", "Permission: ${DiagnosticsPermissions.DISCORD}"))
                return@setCustomItem
            }
            val queued = service.resendNotification(incidentId)
            player.sendMessage(
                text(
                    player,
                    if (queued) "diagnostics.discord.test_queued" else "diagnostics.discord.test_failed",
                    if (queued) "Notification queued." else "Discord is disabled or has no eligible destination."
                )
            )
        }
        menu.setCustomItem(25, { actionItem("Module / service", Material.COMPARATOR, listOf("§7Open related incidents by owner.")) }) {
            if (incident.moduleId != null) {
                DiagnosticsMenu(service, DiagnosticsMenu.Mode.INCIDENTS, moduleFilter = incident.moduleId).open(player)
            } else if (incident.service != null) {
                DiagnosticsMenu(service, DiagnosticsMenu.Mode.INCIDENTS, serviceFilter = incident.service).open(player)
            }
        }
        menu.open()
    }

    private fun apply(player: Player, incidentId: String, action: String, operation: () -> Boolean) {
        val success = operation()
        player.sendMessage(
            text(
                player,
                if (success) "diagnostics.action.success" else "diagnostics.action.failed",
                if (success) "Incident $incidentId $action." else "Could not update $incidentId."
            )
        )
        SmartInventorySyncRegistry.refresh(plugin, "diagnostics")
        DiagnosticsDetailMenu(service).open(player, incidentId)
    }

    private fun headerItem(incident: net.lazz.api.diagnostics.DiagnosticSnapshot): ItemStack {
        val material = when (incident.severity) {
            net.lazz.api.diagnostics.DiagnosticSeverity.CRITICAL -> Material.REDSTONE_BLOCK
            net.lazz.api.diagnostics.DiagnosticSeverity.ERROR -> Material.ORANGE_DYE
            net.lazz.api.diagnostics.DiagnosticSeverity.WARNING -> Material.YELLOW_DYE
            else -> Material.LIGHT_BLUE_DYE
        }
        return ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName("§f${incident.shortId} §7[${incident.severity}]")
            meta.lore = buildList {
                add("§7Server: §f${incident.server.name} §8[${incident.server.id}]")
                add("§7Environment: §f${incident.server.environment}" +
                    (incident.server.network?.let { " §7Network: §f$it" } ?: "") +
                    (incident.server.region?.let { " §7Region: §f$it" } ?: ""))
                incident.server.instanceId?.let { add("§7Instance: §f$it") }
                add("§7Status: §f${incident.status}")
                add("§7Module: §f${incident.moduleId ?: "n/a"} ${incident.moduleVersion ?: ""}")
                add("§7Service: §f${incident.service ?: "n/a"}")
                add("§7Operation: §f${incident.operation ?: "n/a"}")
                add("§7Exception: §f${incident.exceptionType ?: "n/a"}")
                add("§7Message: §f${incident.message.take(100)}")
                add("§7Class: §f${incident.className ?: "n/a"}")
                add("§7Method: §f${incident.methodName ?: "n/a"}")
                add("§7File: §f${incident.fileName ?: "n/a"}:${incident.lineNumber ?: "n/a"}")
                add("§7Thread: §f${incident.thread ?: "n/a"}")
                add("§7First: §f${timeFormat.format(Instant.ofEpochMilli(incident.firstSeenAt))}")
                add("§7Last: §f${timeFormat.format(Instant.ofEpochMilli(incident.lastSeenAt))}")
                add("§7Occurrences: §f${incident.occurrences}")
                add("§7Notification: §f${incident.notificationState}")
                incident.attributes.entries.take(6).forEach { (key, value) ->
                    add("§7$key: §f${value.take(60)}")
                }
            }
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES)
            itemMeta = meta
        }
    }

    private fun actionItem(name: String, material: Material, lore: List<String>): ItemStack =
        ItemStack(material).apply {
            val meta: ItemMeta = itemMeta ?: return@apply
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
