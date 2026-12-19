package net.lazz.core.services.diagnostics

import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.api.diagnostics.DiagnosticSnapshot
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
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class DiagnosticsMenu(
    private val service: DiagnosticsService,
    mode: Mode = Mode.INCIDENTS,
    severity: DiagnosticSeverity? = null,
    status: DiagnosticStatus? = null,
    moduleFilter: String? = null,
    serviceFilter: String? = null
) {

    enum class Mode { INCIDENTS, MODULES, SERVICES }

    private val plugin = service.plugin
    private val messages = CoreMessageResolver(plugin)
    private val incidentKey = NamespacedKey(plugin, "diagnostics_incident")
    private val moduleKey = NamespacedKey(plugin, "diagnostics_module")
    private val serviceKey = NamespacedKey(plugin, "diagnostics_service")
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss")
        .withZone(ZoneOffset.UTC)

    private var currentMode = mode
    private var currentSeverity = severity
    private var currentStatus = status
    private var currentModuleFilter = moduleFilter
    private var currentServiceFilter = serviceFilter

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
            rows = 6,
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
        menu.setItemClickHandler { _, item, _ ->
            val pdc = item.itemMeta?.persistentDataContainer ?: return@setItemClickHandler
            pdc.get(incidentKey, PersistentDataType.STRING)?.let { id ->
                DiagnosticsDetailMenu(service).open(player, id)
                return@setItemClickHandler
            }
            pdc.get(moduleKey, PersistentDataType.STRING)?.let { id ->
                currentMode = Mode.INCIDENTS
                currentModuleFilter = id
                currentServiceFilter = null
                menu.refresh()
                return@setItemClickHandler
            }
            pdc.get(serviceKey, PersistentDataType.STRING)?.let { name ->
                currentMode = Mode.INCIDENTS
                currentServiceFilter = name
                currentModuleFilter = null
                menu.refresh()
            }
        }

        // ================= TOP TOOLBAR =================

        menu.setCustomItem(0, { overviewItem(player) })

        menu.setCustomItem(
            2,
            {
                simpleItem(
                    player,
                    Material.WRITABLE_BOOK,
                    "diagnostics.menu.logs.name",
                    "Logs",
                    listOf(text(player, "diagnostics.menu.logs.lore", "§7Open the log settings and service toggles."))
                )
            }
        ) {
            Bukkit.getScheduler().runTask(plugin, Runnable { LogMenu(plugin.logService).open(player) })
        }

        menu.setCustomItem(4, { discordItem(player) })

        menu.setCustomItem(
            6,
            {
                simpleItem(
                    player,
                    Material.COMPARATOR,
                    "diagnostics.menu.toolbar.config.name",
                    "Diagnostics settings",
                    listOf(
                        text(
                            player,
                            "diagnostics.menu.toolbar.config.lore",
                            "§7Capture, grouping, retention, health and notification settings."
                        ),
                        text(
                            player,
                            "diagnostics.menu.toolbar.config.secrets",
                            "§8Secrets remain in diagnostics.yml/env."
                        )
                    )
                )
            }
        ) {
            DiagnosticsConfigMenu(service).open(player)
        }

        menu.setCustomItem(
            8,
            {
                simpleItem(
                    player,
                    Material.CLOCK,
                    "diagnostics.menu.toolbar.refresh.name",
                    "Refresh",
                    listOf(text(player, "diagnostics.menu.toolbar.refresh.lore", "§7Reload the data shown in this menu."))
                )
            }
        ) {
            menu.refresh()
        }

        // ================= MODE TABS =================

        menu.setControlItem(SmartInventory.SlotType.LEFT_3, { tabItem(player, Mode.INCIDENTS) }) {
            switchMode(menu, Mode.INCIDENTS)
        }
        menu.setControlItem(SmartInventory.SlotType.LEFT_2, { tabItem(player, Mode.MODULES) }) {
            switchMode(menu, Mode.MODULES)
        }
        menu.setControlItem(SmartInventory.SlotType.LEFT_1, { tabItem(player, Mode.SERVICES) }) {
            switchMode(menu, Mode.SERVICES)
        }

        // ================= FILTERS =================
        // LEFT/RIGHT footer slots stay free for SmartInventory pagination arrows.

        menu.setControlItem(SmartInventory.SlotType.RIGHT_1, { severityFilterItem(player) }) {
            currentSeverity = when (currentSeverity) {
                null -> DiagnosticSeverity.DEBUG
                else -> {
                    val values = DiagnosticSeverity.entries
                    values.getOrNull(values.indexOf(currentSeverity) + 1)
                }
            }
            menu.refresh()
        }

        menu.setControlItem(SmartInventory.SlotType.RIGHT_2, { statusFilterItem(player) }) {
            currentStatus = when (currentStatus) {
                null -> DiagnosticStatus.entries.first()
                else -> {
                    val values = DiagnosticStatus.entries
                    values.getOrNull(values.indexOf(currentStatus) + 1)
                }
            }
            menu.refresh()
        }

        menu.setControlItem(SmartInventory.SlotType.RIGHT_3, { clearFiltersItem(player) }) {
            if (hasActiveFilters()) {
                currentSeverity = null
                currentStatus = null
                currentModuleFilter = null
                currentServiceFilter = null
                menu.refresh()
            }
        }

        menu.open()
    }

    private fun switchMode(menu: SmartInventory, target: Mode) {
        if (currentMode == target) return
        currentMode = target
        menu.refresh()
    }

    private fun hasActiveFilters(): Boolean =
        currentSeverity != null ||
            currentStatus != null ||
            currentModuleFilter != null ||
            currentServiceFilter != null

    private fun items(player: Player): List<ItemStack> = when (currentMode) {
        Mode.INCIDENTS -> incidents(player)
        Mode.MODULES -> moduleHealth(player)
        Mode.SERVICES -> serviceHealth(player)
    }

    private fun incidents(player: Player): List<ItemStack> {
        val incidents = service.query(
            status = currentStatus,
            severity = currentSeverity,
            moduleId = currentModuleFilter,
            service = currentServiceFilter,
            limit = 200,
            sort = DiagnosticsService.Sort.SEVERITY
        )
        if (incidents.isEmpty()) {
            return listOf(
                emptyStateItem(
                    player,
                    "diagnostics.menu.empty.incidents",
                    "No matching incidents",
                    "The engine has no incident for the selected filters."
                )
            )
        }
        return incidents.map { incidentItem(player, it) }
    }

    private fun incidentItem(player: Player, incident: DiagnosticSnapshot): ItemStack {
        val material = when (incident.severity) {
            DiagnosticSeverity.CRITICAL -> Material.REDSTONE_BLOCK
            DiagnosticSeverity.ERROR -> Material.ORANGE_DYE
            DiagnosticSeverity.WARNING -> Material.YELLOW_DYE
            DiagnosticSeverity.INFO -> Material.LIGHT_BLUE_DYE
            else -> Material.GRAY_DYE
        }
        return ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(
                "§f${incident.shortId} §8• §f${incident.severity} §8• §f${incident.status}"
            )
            meta.lore = buildList {
                add(text(player, "diagnostics.menu.incident.status", "§7Status: §f{value}", "value" to incident.status))
                incident.moduleId?.let { module ->
                    val version = incident.moduleVersion?.takeIf { it.isNotBlank() }
                    add(
                        text(
                            player,
                            "diagnostics.menu.incident.module",
                            "§7Module: §f{value}",
                            "value" to if (version == null) module else "$module §8v$version"
                        )
                    )
                }
                incident.service?.let { serviceName ->
                    add(
                        text(
                            player,
                            "diagnostics.menu.incident.service",
                            "§7Service: §f{value}",
                            "value" to serviceName
                        )
                    )
                }
                if (incident.moduleId == null && incident.service == null) {
                    add(
                        text(
                            player,
                            "diagnostics.menu.incident.source",
                            "§7Source: §f{value}",
                            "value" to incident.sourceType.name
                        )
                    )
                }
                add(
                    text(
                        player,
                        "diagnostics.menu.incident.exception",
                        "§7Type: §f{value}",
                        "value" to (incident.exceptionType ?: "n/a")
                    )
                )
                add(text(player, "diagnostics.menu.incident.message_label", "§7Message:"))
                addAll(wrap("§f", incident.message))
                add("")
                add(
                    text(
                        player,
                        "diagnostics.menu.incident.occurrences",
                        "§7Occurrences: §f{value}",
                        "value" to incident.occurrences
                    )
                )
                add(
                    text(
                        player,
                        "diagnostics.menu.incident.last_seen",
                        "§7Last seen: §f{value}",
                        "value" to timeFormat.format(Instant.ofEpochMilli(incident.lastSeenAt))
                    )
                )
                add("")
                add(
                    text(
                        player,
                        "diagnostics.menu.incident.click",
                        "§eClick to open details and actions."
                    )
                )
            }
            meta.persistentDataContainer.set(incidentKey, PersistentDataType.STRING, incident.incidentId)
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES)
            itemMeta = meta
        }
    }

    private fun moduleHealth(player: Player): List<ItemStack> {
        val snapshots = service.moduleHealth()
            .sortedWith(compareBy<HealthSnapshot> { healthRank(it.status) }.thenBy { it.moduleId ?: "" })
        if (snapshots.isEmpty()) {
            return listOf(
                emptyStateItem(
                    player,
                    "diagnostics.menu.empty.modules",
                    "No module health data",
                    "No module health checks have been recorded."
                )
            )
        }
        return snapshots.map { health ->
            healthItem(player, health, moduleKey, health.moduleId, health.moduleId ?: health.service)
        }
    }

    private fun serviceHealth(player: Player): List<ItemStack> {
        val snapshots = service.serviceHealth()
            .sortedWith(compareBy<HealthSnapshot> { healthRank(it.status) }.thenBy { it.service ?: "" })
        if (snapshots.isEmpty()) {
            return listOf(
                emptyStateItem(
                    player,
                    "diagnostics.menu.empty.services",
                    "No service health data",
                    "No service health reports have been recorded."
                )
            )
        }
        return snapshots.map { health ->
            healthItem(player, health, serviceKey, health.service, health.service ?: health.moduleId)
        }
    }

    private fun healthRank(status: HealthStatus): Int = when (status) {
        HealthStatus.FAILED -> 0
        HealthStatus.UNHEALTHY -> 1
        HealthStatus.DEGRADED -> 2
        HealthStatus.STOPPING -> 3
        HealthStatus.STARTING -> 4
        HealthStatus.UNKNOWN -> 5
        HealthStatus.DISABLED -> 6
        HealthStatus.HEALTHY -> 7
    }

    private fun healthItem(
        player: Player,
        health: HealthSnapshot,
        key: NamespacedKey,
        identifier: String?,
        displayName: String?
    ): ItemStack {
        val name = displayName ?: "unknown"
        val material = materialFor(health.status)
        return ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName("§f$name §8• §f${health.status}")
            meta.lore = buildList {
                add(text(player, "diagnostics.menu.health.status", "§7Status: §f{value}", "value" to health.status))
                health.message?.let { message ->
                    add(text(player, "diagnostics.menu.health.message", "§7Message:"))
                    addAll(wrap("§f", message))
                }
                add(
                    text(
                        player,
                        "diagnostics.menu.health.failures",
                        "§7Consecutive failures: §f{value}",
                        "value" to health.consecutiveFailures
                    )
                )
                add(
                    text(
                        player,
                        "diagnostics.menu.health.active_incidents",
                        "§7Active incidents: §f{value}",
                        "value" to health.activeIncidents
                    )
                )
                health.lastError?.let { error ->
                    add(text(player, "diagnostics.menu.health.last_error", "§7Last error:"))
                    addAll(wrap("§c", error))
                }
                add(
                    text(
                        player,
                        "diagnostics.menu.health.last_check",
                        "§7Last check: §f{value}",
                        "value" to timeFormat.format(Instant.ofEpochMilli(health.lastCheckedAt))
                    )
                )
                add("")
                add(
                    text(
                        player,
                        "diagnostics.menu.health.click",
                        "§eClick to view related incidents."
                    )
                )
            }
            identifier?.let { meta.persistentDataContainer.set(key, PersistentDataType.STRING, it) }
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES)
            itemMeta = meta
        }
    }

    private fun overviewItem(player: Player): ItemStack {
        val stats = service.statistics()
        val server = service.serverInfo()
        val material = when {
            stats.criticalIncidents > 0 -> Material.REDSTONE_BLOCK
            stats.errorIncidents > 0 -> Material.ORANGE_DYE
            stats.warningIncidents > 0 || stats.degradedModules > 0 -> Material.YELLOW_DYE
            else -> Material.EMERALD
        }
        val lore = buildList {
            add(text(player, "diagnostics.menu.overview.summary", "§7Incident center, health and alerts."))
            add("")
            add(text(player, "diagnostics.menu.overview.server", "§7Server: §f{value}", "value" to server.name))
            add(
                text(
                    player,
                    "diagnostics.menu.overview.environment",
                    "§7Environment: §f{value}",
                    "value" to server.environment
                )
            )
            server.region?.let {
                add(text(player, "diagnostics.menu.overview.region", "§7Region: §f{value}", "value" to it))
            }
            server.network?.let {
                add(text(player, "diagnostics.menu.overview.network", "§7Network: §f{value}", "value" to it))
            }
            server.instanceId?.let {
                add(text(player, "diagnostics.menu.overview.instance", "§7Instance: §f{value}", "value" to it))
            }
            add("")
            add(
                text(
                    player,
                    "diagnostics.menu.overview.incidents",
                    "§7Incidents: §f{open} open §7/ §f{total} total",
                    "open" to stats.openIncidents,
                    "total" to stats.totalIncidents
                )
            )
            add(
                text(
                    player,
                    "diagnostics.menu.overview.severities",
                    "§cCritical: {critical} §6Errors: {error} §eWarnings: {warning}",
                    "critical" to stats.criticalIncidents,
                    "error" to stats.errorIncidents,
                    "warning" to stats.warningIncidents
                )
            )
            add(
                text(
                    player,
                    "diagnostics.menu.overview.degraded_modules",
                    "§7Degraded modules: §f{value}",
                    "value" to stats.degradedModules
                )
            )
            add(
                text(
                    player,
                    "diagnostics.menu.overview.unavailable_services",
                    "§7Unavailable services: §f{value}",
                    "value" to stats.unavailableServices
                )
            )
            add(
                text(
                    player,
                    "diagnostics.menu.overview.notifications",
                    "§7Notifications pending: §f{pending} §7dropped: §f{dropped}",
                    "pending" to stats.pendingNotifications,
                    "dropped" to stats.droppedNotifications
                )
            )
        }
        return item(material, text(player, "diagnostics.menu.overview.name", "Overview"), lore)
    }

    private fun tabItem(player: Player, target: Mode): ItemStack {
        val stats = service.statistics()
        val active = currentMode == target
        val material = when (target) {
            Mode.INCIDENTS -> when {
                stats.criticalIncidents > 0 -> Material.REDSTONE_BLOCK
                stats.errorIncidents > 0 -> Material.ORANGE_DYE
                stats.warningIncidents > 0 -> Material.YELLOW_DYE
                else -> Material.REDSTONE_TORCH
            }
            Mode.MODULES -> Material.GRASS_BLOCK
            Mode.SERVICES -> Material.BEACON
        }
        val fallbackName = when (target) {
            Mode.INCIDENTS -> "Incidents"
            Mode.MODULES -> "Module health"
            Mode.SERVICES -> "Service health"
        }
        val nameKey = when (target) {
            Mode.INCIDENTS -> "diagnostics.menu.tabs.incidents.name"
            Mode.MODULES -> "diagnostics.menu.tabs.modules.name"
            Mode.SERVICES -> "diagnostics.menu.tabs.services.name"
        }
        val lore = buildList {
            when (target) {
                Mode.INCIDENTS -> add(
                    text(
                        player,
                        "diagnostics.menu.tabs.incidents.count",
                        "§7Open: §f{open} §8/ §f{total} §7total",
                        "open" to stats.openIncidents,
                        "total" to stats.totalIncidents
                    )
                )
                Mode.MODULES -> add(
                    text(
                        player,
                        "diagnostics.menu.tabs.modules.count",
                        "§7Tracked: §f{count} §7degraded: §f{degraded}",
                        "count" to service.moduleHealth().size,
                        "degraded" to stats.degradedModules
                    )
                )
                Mode.SERVICES -> add(
                    text(
                        player,
                        "diagnostics.menu.tabs.services.count",
                        "§7Tracked: §f{count} §7unavailable: §f{unavailable}",
                        "count" to service.serviceHealth().size,
                        "unavailable" to stats.unavailableServices
                    )
                )
            }
            add("")
            add(
                if (active) {
                    text(player, "diagnostics.menu.tabs.active", "§aCurrently selected")
                } else {
                    text(player, "diagnostics.menu.tabs.select", "§eClick to open this view.")
                }
            )
        }
        return item(material, text(player, nameKey, fallbackName), lore, glowing = active)
    }

    private fun severityFilterItem(player: Player): ItemStack {
        val label = currentSeverity?.name ?: text(player, "diagnostics.menu.filter_severity.all", "ALL")
        val glow = currentSeverity != null && currentMode == Mode.INCIDENTS
        val material = when (currentSeverity) {
            null -> Material.HOPPER
            DiagnosticSeverity.CRITICAL -> Material.REDSTONE_BLOCK
            DiagnosticSeverity.ERROR -> Material.ORANGE_DYE
            DiagnosticSeverity.WARNING -> Material.YELLOW_DYE
            DiagnosticSeverity.INFO -> Material.LIGHT_BLUE_DYE
            DiagnosticSeverity.DEBUG -> Material.GRAY_DYE
        }
        return item(
            material,
            text(
                player,
                "diagnostics.menu.filter_severity.value_name",
                "§fSeverity: {value}",
                "value" to label
            ),
            listOf(
                text(
                    player,
                    "diagnostics.menu.filter_severity.current",
                    "§7Current: §f{value}",
                    "value" to label
                ),
                text(player, "diagnostics.menu.filter_severity.hint", "§eClick to cycle severity filters.")
            ),
            glowing = glow
        )
    }

    private fun statusFilterItem(player: Player): ItemStack {
        val label = currentStatus?.name ?: text(player, "diagnostics.menu.filter_status.all", "ALL")
        val glow = currentStatus != null && currentMode == Mode.INCIDENTS
        val material = when (currentStatus) {
            null -> Material.HOPPER
            DiagnosticStatus.OPEN -> Material.RED_DYE
            DiagnosticStatus.ACKNOWLEDGED -> Material.YELLOW_DYE
            DiagnosticStatus.INVESTIGATING -> Material.SPYGLASS
            DiagnosticStatus.RESOLVED -> Material.LIME_DYE
            DiagnosticStatus.SUPPRESSED -> Material.GRAY_DYE
        }
        return item(
            material,
            text(
                player,
                "diagnostics.menu.filter_status.value_name",
                "§fStatus: {value}",
                "value" to label
            ),
            listOf(
                text(
                    player,
                    "diagnostics.menu.filter_status.current",
                    "§7Current: §f{value}",
                    "value" to label
                ),
                text(player, "diagnostics.menu.filter_status.hint", "§eClick to cycle status filters.")
            ),
            glowing = glow
        )
    }

    private fun clearFiltersItem(player: Player): ItemStack {
        if (!hasActiveFilters()) {
            return item(
                Material.GRAY_DYE,
                text(player, "diagnostics.menu.filters_clear.none", "§fNo filters"),
                listOf(text(player, "diagnostics.menu.filters_clear.none_lore", "§7No filter is active."))
            )
        }
        val lore = buildList {
            currentSeverity?.let {
                add(
                    text(
                        player,
                        "diagnostics.menu.filters_clear.severity",
                        "§7Severity: §f{value}",
                        "value" to it.name
                    )
                )
            }
            currentStatus?.let {
                add(
                    text(
                        player,
                        "diagnostics.menu.filters_clear.status",
                        "§7Status: §f{value}",
                        "value" to it.name
                    )
                )
            }
            currentModuleFilter?.let {
                add(
                    text(
                        player,
                        "diagnostics.menu.filters_clear.module",
                        "§7Module: §f{value}",
                        "value" to it
                    )
                )
            }
            currentServiceFilter?.let {
                add(
                    text(
                        player,
                        "diagnostics.menu.filters_clear.service",
                        "§7Service: §f{value}",
                        "value" to it
                    )
                )
            }
            add("")
            add(text(player, "diagnostics.menu.filters_clear.hint", "§eClick to clear all filters."))
        }
        return item(
            Material.BARRIER,
            text(player, "diagnostics.menu.filters_clear.name", "§fClear filters"),
            lore
        )
    }

    private fun discordItem(player: Player): ItemStack {
        val statuses = service.discordStatus()
        val enabled = service.isDiscordEnabled()
        val lore = buildList {
            add(
                text(
                    player,
                    "diagnostics.menu.discord.enabled",
                    "§7Enabled: §f{value}",
                    "value" to enabled
                )
            )
            if (statuses.isEmpty()) {
                add(text(player, "diagnostics.menu.discord.none", "§7No destinations configured."))
            } else {
                statuses.forEach { (id, state) ->
                    add(
                        text(
                            player,
                            "diagnostics.menu.discord.destination",
                            "§7- §f{id}§7: §e{state}",
                            "id" to id,
                            "state" to state
                        )
                    )
                }
            }
            add("")
            add(
                text(
                    player,
                    "diagnostics.menu.discord.metrics",
                    "§7Sent: §f{sent} §7Failed: §f{failed} §7Pending: §f{pending} §7Dropped: §f{dropped}",
                    "sent" to service.notificationsSent(),
                    "failed" to service.notificationsFailed(),
                    "pending" to service.notificationsPending(),
                    "dropped" to service.notificationsDropped()
                )
            )
            service.lastDiscordError()?.let { error ->
                add(text(player, "diagnostics.menu.discord.last_error", "§cLast error:"))
                addAll(wrap("§c", error))
            }
        }
        return item(
            if (enabled) Material.ENDER_EYE else Material.ENDER_PEARL,
            text(player, "diagnostics.menu.discord.name", "Discord notifications"),
            lore
        )
    }

    private fun emptyStateItem(
        player: Player,
        key: String,
        fallbackName: String,
        fallbackLore: String
    ): ItemStack = simpleItem(
        player,
        Material.LIME_DYE,
        "$key.name",
        fallbackName,
        listOf(text(player, "$key.lore", fallbackLore))
    )

    private fun simpleItem(
        player: Player,
        material: Material,
        key: String,
        fallbackName: String,
        lore: List<String>
    ): ItemStack = item(material, text(player, key, fallbackName), lore)

    private fun item(material: Material, name: String, lore: List<String>, glowing: Boolean = false): ItemStack =
        ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(name)
            meta.lore = lore
            if (glowing) {
                meta.addEnchant(Enchantment.UNBREAKING, 1, true)
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS)
            }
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

    private fun wrap(prefix: String, text: String, width: Int = 48): List<String> {
        val normalized = text.replace('\n', ' ').trim()
        if (normalized.isEmpty()) return listOf("$prefix-")
        val lines = mutableListOf<String>()
        val current = StringBuilder()
        normalized.split(Regex("\\s+")).forEach { word ->
            if (current.isNotEmpty() && current.length + 1 + word.length > width) {
                lines += current.toString()
                current.clear()
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(word)
        }
        if (current.isNotEmpty()) lines += current.toString()
        return lines.mapIndexed { index, line -> if (index == 0) "$prefix$line" else "§7  $line" }
    }

    private fun text(
        player: Player,
        key: String,
        fallback: String,
        vararg placeholders: Pair<String, Any>
    ): String {
        val value = messages.get(player, key, *placeholders)
        if (!value.startsWith("§cMissing:")) return value
        return placeholders.fold(fallback) { acc, (name, replacement) ->
            acc.replace("{$name}", replacement.toString())
        }
    }
}
