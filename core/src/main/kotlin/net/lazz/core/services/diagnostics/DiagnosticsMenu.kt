package net.lazz.core.services.diagnostics

import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.api.diagnostics.DiagnosticStatus
import net.lazz.api.diagnostics.HealthSnapshot
import net.lazz.api.diagnostics.HealthStatus
import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.log.LogMenu
import net.lazz.core.services.module.menu.ModuleMenu
import net.lazz.core.services.smartiventory.SmartInventory
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class DiagnosticsMenu(
    private val service: DiagnosticsService,
    private val mode: Mode = Mode.INCIDENTS,
    private val severity: DiagnosticSeverity? = null,
    private val status: DiagnosticStatus? = null,
    private val moduleFilter: String? = null,
    private val serviceFilter: String? = null
) {

    enum class Mode { INCIDENTS, MODULES, SERVICES }

    private val plugin = service.plugin
    private val messages = CoreMessageResolver(plugin)
    private val incidentKey = NamespacedKey(plugin, "diagnostics_incident")
    private val moduleKey = NamespacedKey(plugin, "diagnostics_module")
    private val serviceKey = NamespacedKey(plugin, "diagnostics_service")
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss")
        .withZone(ZoneOffset.UTC)

    fun open(player: Player) {
        if (!DiagnosticsPermissions.allows(player, DiagnosticsPermissions.VIEW)) {
            player.sendMessage(text(player, "diagnostics.no_permission", "Permission: ${DiagnosticsPermissions.VIEW}"))
            return
        }
        val controls = messages.smartInventory(player)
        val menu = SmartInventory(
            holderName = "diagnostics",
            title = text(player, "diagnostics.menu.title", "Diagnostics & Alerts"),
            items = emptyList(),
            player = player,
            isPaginated = true,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("diagnostics"),
            backMenuAction = { ModuleMenu(plugin).open(player) },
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

        menu.setItemsProvider { items(player) }
        menu.setItemClickHandler { event, item, _ ->
            val meta = item.itemMeta ?: return@setItemClickHandler
            val pdc = meta.persistentDataContainer
            pdc.get(incidentKey, PersistentDataType.STRING)?.let { id ->
                DiagnosticsDetailMenu(service).open(player, id)
                return@setItemClickHandler
            }
            pdc.get(moduleKey, PersistentDataType.STRING)?.let { id ->
                DiagnosticsMenu(service, Mode.INCIDENTS, moduleFilter = id).open(player)
                return@setItemClickHandler
            }
            pdc.get(serviceKey, PersistentDataType.STRING)?.let { name ->
                DiagnosticsMenu(service, Mode.INCIDENTS, serviceFilter = name).open(player)
            }
        }

        menu.setControlItem(SmartInventory.SlotType.LEFT_3, { overviewItem(player) }) {
            DiagnosticsMenu(service, Mode.INCIDENTS).open(player)
        }
        menu.setControlItem(SmartInventory.SlotType.LEFT_2, { healthButton(player, Mode.MODULES) }) {
            DiagnosticsMenu(service, Mode.MODULES).open(player)
        }
        menu.setControlItem(SmartInventory.SlotType.LEFT_1, { healthButton(player, Mode.SERVICES) }) {
            DiagnosticsMenu(service, Mode.SERVICES).open(player)
        }
        menu.setControlItem(SmartInventory.SlotType.LEFT, { filterItem(player) }) {
            val next = when (severity) {
                null -> DiagnosticSeverity.WARNING
                DiagnosticSeverity.WARNING -> DiagnosticSeverity.ERROR
                DiagnosticSeverity.ERROR -> DiagnosticSeverity.CRITICAL
                else -> null
            }
            DiagnosticsMenu(service, mode, next, status, moduleFilter, serviceFilter).open(player)
        }
        menu.setControlItem(SmartInventory.SlotType.RIGHT, { statusFilterItem(player) }) {
            val values = DiagnosticStatus.entries
            val next = when (status) {
                null -> values.first()
                else -> values.getOrNull(values.indexOf(status) + 1)
            }
            DiagnosticsMenu(service, mode, severity, next, moduleFilter, serviceFilter).open(player)
        }
        menu.setControlItem(SmartInventory.SlotType.RIGHT_1, { simpleItem(player, Material.WRITABLE_BOOK, "diagnostics.menu.logs.name", "Logs", listOf("§7Open the log settings and service toggles.")) }) {
            Bukkit.getScheduler().runTask(plugin, Runnable { LogMenu(plugin.logService).open(player) })
        }
        menu.setControlItem(SmartInventory.SlotType.RIGHT_2, { discordItem(player) }) {
            DiagnosticsMenu(service, Mode.INCIDENTS).open(player)
        }
        menu.setControlItem(SmartInventory.SlotType.RIGHT_3, { simpleItem(player, Material.COMPARATOR, "diagnostics.config.name", "Diagnostics settings", listOf("§7Capture, grouping, retention, health and notification settings.", "§7Secrets remain in diagnostics.yml/env.")) }) {
            DiagnosticsConfigMenu(service).open(player)
        }
        menu.open()
    }

    private fun items(player: Player): List<ItemStack> = when (mode) {
        Mode.INCIDENTS -> incidents(player)
        Mode.MODULES -> moduleHealth(player)
        Mode.SERVICES -> serviceHealth(player)
    }

    private fun incidents(player: Player): List<ItemStack> {
        val incidents = service.query(
            status = status,
            severity = severity,
            moduleId = moduleFilter,
            service = serviceFilter,
            limit = 28,
            sort = DiagnosticsService.Sort.SEVERITY
        )
        if (incidents.isEmpty()) {
            return listOf(
                simpleItem(
                    player,
                    Material.LIME_DYE,
                    "diagnostics.menu.empty.name",
                    "No matching incidents",
                    listOf("§7The engine has no active incident for this filter.")
                )
            )
        }
        return incidents.map { incident ->
            val material = when (incident.severity) {
                DiagnosticSeverity.CRITICAL -> Material.REDSTONE_BLOCK
                DiagnosticSeverity.ERROR -> Material.ORANGE_DYE
                DiagnosticSeverity.WARNING -> Material.YELLOW_DYE
                DiagnosticSeverity.INFO -> Material.LIGHT_BLUE_DYE
                else -> Material.GRAY_DYE
            }
            ItemStack(material).apply {
                val meta = itemMeta ?: return@apply
                meta.setDisplayName("§f${incident.shortId} §7[${incident.severity}]")
                meta.lore = buildList {
                    add("§7Status: §f${incident.status}")
                    add("§7Source: §f${incident.moduleId ?: incident.service ?: incident.sourceType.name}")
                    add("§7Exception: §f${incident.exceptionType ?: "n/a"}")
                    add("§7Message: §f${incident.message.take(90)}")
                    add("§7Occurrences: §f${incident.occurrences}")
                    add("§7Last: §f${timeFormat.format(Instant.ofEpochMilli(incident.lastSeenAt))}")
                    add("")
                    add("§eClick for details and actions.")
                }
                meta.persistentDataContainer.set(incidentKey, PersistentDataType.STRING, incident.incidentId)
                meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES)
                itemMeta = meta
            }
        }
    }

    private fun moduleHealth(player: Player): List<ItemStack> {
        val snapshots = service.moduleHealth()
        if (snapshots.isEmpty()) {
            return listOf(simpleItem(player, Material.LIME_DYE, "diagnostics.menu.empty.name", "No module health data", listOf("§7No module health checks have been recorded.")))
        }
        return snapshots.map { health ->
            healthItem(player, health, moduleKey, health.moduleId)
        }
    }

    private fun serviceHealth(player: Player): List<ItemStack> {
        val snapshots = service.serviceHealth()
        if (snapshots.isEmpty()) {
            return listOf(simpleItem(player, Material.LIME_DYE, "diagnostics.menu.empty.name", "No service health data", listOf("§7No service health reports have been recorded.")))
        }
        return snapshots.map { health ->
            healthItem(player, health, serviceKey, health.service)
        }
    }

    private fun healthItem(
        player: Player,
        health: HealthSnapshot,
        key: NamespacedKey,
        identifier: String?
    ): ItemStack {
        val name = health.moduleId ?: health.service ?: "unknown"
        val material = materialFor(health.status)
        return ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName("§f$name §7[${health.status}]")
            meta.lore = buildList {
                add("§7Status: §f${health.status}")
                health.message?.let { add("§7Message: §f${it.take(90)}") }
                add("§7Consecutive failures: §f${health.consecutiveFailures}")
                add("§7Active incidents: §f${health.activeIncidents}")
                health.lastError?.let { add("§7Last error: §f${it.take(90)}") }
                add("§7Last check: §f${timeFormat.format(Instant.ofEpochMilli(health.lastCheckedAt))}")
                add("")
                add("§eClick to view related incidents.")
            }
            identifier?.let { meta.persistentDataContainer.set(key, PersistentDataType.STRING, it) }
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES)
            itemMeta = meta
        }
    }

    private fun overviewItem(player: Player): ItemStack {
        val stats = service.statistics()
        return simpleItem(
            player,
            if (stats.criticalIncidents > 0) Material.REDSTONE_BLOCK
            else if (stats.errorIncidents > 0) Material.ORANGE_DYE
            else if (stats.warningIncidents > 0) Material.YELLOW_DYE
            else Material.EMERALD,
            "diagnostics.menu.overview.name",
            "Overview",
            listOf(
                "§7Server: §f${service.serverInfo().name}",
                "§7Environment: §f${service.serverInfo().environment}",
                "§7Open incidents: §f${stats.openIncidents}/${stats.totalIncidents}",
                "§7Critical: §c${stats.criticalIncidents} §7Errors: §6${stats.errorIncidents} §7Warnings: §e${stats.warningIncidents}",
                "§7Degraded modules: §f${stats.degradedModules}",
                "§7Unavailable services: §f${stats.unavailableServices}",
                "§7Discord pending: §f${stats.pendingNotifications} §7dropped: §f${stats.droppedNotifications}"
            )
        )
    }

    private fun healthButton(player: Player, target: Mode): ItemStack {
        val stats = service.statistics()
        val name = if (target == Mode.MODULES) "Module health" else "Service health"
        return simpleItem(
            player,
            if (target == Mode.MODULES) Material.GRASS_BLOCK else Material.BEACON,
            if (target == Mode.MODULES) "diagnostics.menu.modules.name" else "diagnostics.menu.services.name",
            name,
            listOf(
                "§7Click to open $name.",
                if (target == Mode.MODULES) "§7Tracked: §f${service.moduleHealth().size} §7degraded: §f${stats.degradedModules}"
                else "§7Tracked: §f${service.serviceHealth().size} §7unavailable: §f${stats.unavailableServices}"
            )
        )
    }

    private fun filterItem(player: Player): ItemStack = simpleItem(
        player,
        Material.HOPPER,
        "diagnostics.menu.filter_severity.name",
        "Severity filter: ${severity?.name ?: "ALL"}",
        listOf("§7Click to cycle severity filters.", "§7Current: §f${severity?.name ?: "ALL"}")
    )

    private fun statusFilterItem(player: Player): ItemStack = simpleItem(
        player,
        Material.HOPPER,
        "diagnostics.menu.filter_status.name",
        "Status filter: ${status?.name ?: "ALL"}",
        listOf("§7Click to cycle status filters.", "§7Current: §f${status?.name ?: "ALL"}")
    )

    private fun discordItem(player: Player): ItemStack {
        val statuses = service.discordStatus()
        return simpleItem(
            player,
            if (service.isDiscordEnabled()) Material.ENDER_EYE else Material.ENDER_PEARL,
            "diagnostics.menu.discord.name",
            "Discord notifications",
            buildList {
                add("§7Enabled: §f${service.isDiscordEnabled()}")
                if (statuses.isEmpty()) add("§7No destinations configured.")
                statuses.forEach { (id, state) -> add("§7- §f$id§7: §e$state") }
                add("§7Sent: §f${service.notificationsSent()} §7Failed: §f${service.notificationsFailed()}")
            }
        )
    }

    private fun simpleItem(
        player: Player,
        material: Material,
        key: String,
        fallbackName: String,
        lore: List<String>
    ): ItemStack = ItemStack(material).apply {
        val meta = itemMeta ?: return@apply
        meta.setDisplayName("§f${text(player, key, fallbackName)}")
        meta.lore = lore
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES)
        itemMeta = meta
    }

    private fun materialFor(status: HealthStatus): Material = when (status) {
        HealthStatus.HEALTHY -> Material.LIME_DYE
        HealthStatus.DEGRADED -> Material.YELLOW_DYE
        HealthStatus.UNHEALTHY -> Material.ORANGE_DYE
        HealthStatus.FAILED -> Material.REDSTONE_BLOCK
        HealthStatus.DISABLED -> Material.GRAY_DYE
        HealthStatus.STARTING, HealthStatus.STOPPING -> Material.CLOCK
        else -> Material.WHITE_DYE
    }

    private fun text(player: Player, key: String, fallback: String): String {
        val value = messages.get(player, key)
        return if (value.startsWith("§cMissing:")) fallback else value
    }
}
