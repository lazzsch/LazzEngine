package net.lazz.core.services.module.menu

import net.lazz.core.Core
import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.diagnostics.DiagnosticsMenu
import net.lazz.core.services.diagnostics.DiagnosticsPermissions
import net.lazz.core.services.diagnostics.DiagnosticsService
import net.lazz.core.services.log.LogMenu
import net.lazz.core.services.module.ModulePermissions
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.data.ModuleView
import net.lazz.core.services.smartiventory.SmartInventory
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.enchantments.Enchantment
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

class ModuleMenu(plugin: Core) {

    private val manager = plugin.services.get<ModuleService>()
    private val diagnostics = plugin.diagnosticsOrNull()
    private val messages = CoreMessageResolver(plugin)
    private val moduleIdKey = NamespacedKey(plugin, "module_menu_id")

    fun open(player: Player) {
        val controls = messages.smartInventory(player)
        val canLoadModules = ModulePermissions.allows(player, ModulePermissions.LOAD)
        val canOpenServices = ModulePermissions.allows(player, ModulePermissions.SERVICES)

        val menu = SmartInventory(
            holderName = "modules",
            title = messages.get(player, "module.menu.title", "version" to manager.plugin.description.version),
            items = emptyList(),
            player = player,
            isPaginated = true,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "diagnostics"),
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

        menu.setItemsProvider {
            manager.getModules()
                .sortedWith(compareByDescending<ModuleView> { it.enabled }.thenBy { it.id.lowercase() })
                .map { createModuleItem(player, it) }
                .ifEmpty { listOf(createEmptyItem(player)) }
        }

        menu.setItemClickHandler { _, item, _ ->
            val id = item.itemMeta
                ?.persistentDataContainer
                ?.get(moduleIdKey, PersistentDataType.STRING)
                ?: return@setItemClickHandler

            ModuleDetailMenu(manager).open(player, id)
        }

        menu.setControlItem(SmartInventory.SlotType.LEFT_1, { createLoadButton(player, canLoadModules) }) {
            if (!ModulePermissions.allows(player, ModulePermissions.LOAD)) {
                player.sendMessage(
                    messages.get(
                        player,
                        "module.shared.no_permission",
                        "permission" to ModulePermissions.LOAD
                    )
                )
                return@setControlItem
            }

            player.sendMessage(messages.get(player, "module.menu.messages.refreshing"))

            menu.runLoadingProcess(
                plugin = manager.plugin,
                task = { manager.loadNewModulesAsync() },
                isSuccess = { result ->
                    result != null && result.hasNew && result.errors == 0
                }
            ) { result, _ ->
                if (result == null) {
                    player.sendMessage(messages.get(player, "module.menu.messages.unexpected_error"))
                    return@runLoadingProcess
                }

                when {
                    result.empty -> player.sendMessage(messages.get(player, "module.menu.messages.none_found"))
                    result.hasNew && result.errors == 0 -> player.sendMessage(
                        messages.get(player, "module.menu.messages.loaded_success", "loaded" to result.loaded)
                    )

                    result.hasNew && result.errors > 0 -> player.sendMessage(
                        messages.get(
                            player,
                            "module.menu.messages.loaded_partial",
                            "loaded" to result.loaded,
                            "errors" to result.errors
                        )
                    )

                    else -> player.sendMessage(messages.get(player, "module.menu.messages.no_new"))
                }
            }
        }

        menu.setControlItem(SmartInventory.SlotType.RIGHT_1, { createLogSettingsButton(player, canOpenServices) }) { click ->
            if (!ModulePermissions.allows(player, ModulePermissions.SERVICES)) {
                player.sendMessage(
                    messages.get(
                        player,
                        "module.shared.no_permission",
                        "permission" to ModulePermissions.SERVICES
                    )
                )
                return@setControlItem
            }

            val target = click.whoClicked as? Player ?: return@setControlItem
            Bukkit.getScheduler().runTask(manager.plugin, Runnable {
                LogMenu(manager.plugin.logService).open(target)
            })
        }

        menu.setControlItem(SmartInventory.SlotType.RIGHT_2, { createDiagnosticsButton(player) }) {
            if (!DiagnosticsPermissions.allows(player, DiagnosticsPermissions.VIEW)) {
                player.sendMessage(
                    messages.get(
                        player,
                        "module.shared.no_permission",
                        "permission" to DiagnosticsPermissions.VIEW
                    )
                )
                return@setControlItem
            }
            val target = it.whoClicked as? Player ?: return@setControlItem
            DiagnosticsMenu(manager.plugin.services.get<DiagnosticsService>()).open(target)
        }

        menu.open()
    }

    private fun createDiagnosticsButton(player: Player): ItemStack {
        val statistics = diagnostics?.statistics()
        val critical = statistics?.criticalIncidents ?: 0
        val errors = statistics?.errorIncidents ?: 0
        val warnings = statistics?.warningIncidents ?: 0
        val state = when {
            critical > 0 -> "§cCRITICAL"
            errors > 0 -> "§6ERROR"
            warnings > 0 || (statistics?.degradedModules ?: 0) > 0 -> "§eWARNING"
            else -> "§aHEALTHY"
        }
        val material = when {
            critical > 0 -> Material.REDSTONE_BLOCK
            errors > 0 -> Material.ORANGE_DYE
            warnings > 0 || (statistics?.degradedModules ?: 0) > 0 -> Material.YELLOW_DYE
            else -> Material.EMERALD
        }
        val lastIncident = diagnostics?.query(limit = 1, sort = DiagnosticsService.Sort.RECENT)?.firstOrNull()
        val server = diagnostics?.serverInfo()
        return ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(messages.get(player, "diagnostics.menu.button.name"))
            meta.lore = buildList {
                add(messages.get(player, "diagnostics.menu.button.summary"))
                add("")
                add("§7Engine state: $state")
                server?.let {
                    add("§7Server: §f${it.name} §8[${it.id}]")
                    add("§7Environment: §f${it.environment}" +
                        (it.region?.let { region -> " §7Region: §f$region" } ?: "") +
                        (it.network?.let { network -> " §7Network: §f$network" } ?: ""))
                    it.instanceId?.let { instance -> add("§7Instance: §f$instance") }
                }
                add("§7Active incidents: §f${statistics?.openIncidents ?: 0}")
                add("§cCritical: $critical §6Errors: $errors §eWarnings: $warnings")
                add("§7Degraded modules: §f${statistics?.degradedModules ?: 0}")
                add("§7Unavailable services: §f${statistics?.unavailableServices ?: 0}")
                add("§7Pending Discord: §f${statistics?.pendingNotifications ?: 0}")
                if (lastIncident != null) {
                    add("")
                    add("§7Last incident: §f${lastIncident.shortId} §8[${lastIncident.severity}]")
                    add("§7${lastIncident.moduleId ?: lastIncident.service ?: "core"}: §f${lastIncident.message.take(60)}")
                } else {
                    add("")
                    add("§7Last incident: §anone")
                }
                add("")
                add(messages.get(player, "diagnostics.menu.button.open"))
            }
            meta.addEnchant(Enchantment.UNBREAKING, 1, true)
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES)
            itemMeta = meta
        }
    }

    private fun createModuleItem(player: Player, module: ModuleView): ItemStack {
        val allModules = manager.getModules()
        val dependents = manager.getDependents(module.id)

        val isBroken = !module.enabled && module.depends.any { dep ->
            !allModules.any { it.id.equals(dep, true) && it.enabled }
        }

        val material = when {
            module.enabled -> Material.LIME_CONCRETE
            isBroken -> Material.ORANGE_CONCRETE
            else -> Material.RED_CONCRETE
        }

        return ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            val isNew = module.hasNew

            meta.setDisplayName(
                buildString {
                    append(if (module.enabled) "§a" else "§c")
                    append(module.id)

                    if (isNew) {
                        append(" §e(")
                        append(messages.get(player, "module.menu.item.new_tag"))
                        append(")")
                    }
                }
            )

            meta.lore = buildList {
                add(messages.get(player, "module.menu.item.name", "value" to module.name))
                add(messages.get(player, "module.menu.item.version", "value" to module.version))
                add("")
                add(statusText(player, module.enabled))

                diagnostics?.healthForModule(module.id)?.let { health ->
                    add("")
                    add(messages.get(player, "diagnostics.menu.module_health", "status" to health.status))
                    val active = diagnostics.incidentsForModule(module.id, 100)
                        .count { it.status != net.lazz.api.diagnostics.DiagnosticStatus.RESOLVED }
                    add(messages.get(player, "diagnostics.menu.module_incidents", "count" to active))
                    health.lastError?.let { error ->
                        add(messages.get(player, "diagnostics.menu.module_last_error", "error" to error.take(60)))
                    }
                }

                if (isBroken) {
                    add("")
                    add(messages.get(player, "module.menu.item.invalid_title"))
                    add(messages.get(player, "module.menu.item.invalid_description"))
                }

                if (module.depends.isNotEmpty()) {
                    add("")
                    add(messages.get(player, "module.menu.item.depends_title"))

                    module.depends.forEach { dep ->
                        val loaded = allModules.any { it.id.equals(dep, true) && it.enabled }
                        val color = if (loaded) "§a" else "§c"
                        add("§7- $color$dep")
                    }
                }

                if (module.softDepends.isNotEmpty()) {
                    add("")
                    add(messages.get(player, "module.menu.item.soft_depends_title"))

                    module.softDepends.forEach { dep ->
                        val loaded = allModules.any { it.id.equals(dep, true) && it.enabled }
                        val color = if (loaded) "§a" else "§7"
                        add("§7- $color$dep")
                    }
                }

                if (dependents.isNotEmpty()) {
                    add("")
                    add(messages.get(player, "module.menu.item.dependents_title"))
                    dependents.forEach { dependent ->
                        add("§7- §f$dependent")
                    }
                    add("")
                    add(messages.get(player, "module.menu.item.dependent_warning"))
                }

                add("")
                add(messages.get(player, "module.menu.item.click_manage"))
            }

            meta.persistentDataContainer.set(moduleIdKey, PersistentDataType.STRING, module.id)
            meta.addEnchant(Enchantment.UNBREAKING, 1, true)
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS)
            itemMeta = meta
        }
    }

    private fun createEmptyItem(player: Player): ItemStack {
        return ItemStack(Material.BARRIER).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(messages.get(player, "module.menu.empty.name"))
            meta.lore = messages.getList(player, "module.menu.empty.lore")
            itemMeta = meta
        }
    }

    private fun createLoadButton(player: Player, allowed: Boolean): ItemStack {
        return if (allowed) {
            ItemStack(Material.EMERALD).apply {
                val meta = itemMeta ?: return@apply
                meta.setDisplayName(messages.get(player, "module.menu.load_button.name"))
                meta.lore = messages.getList(player, "module.menu.load_button.lore")
                meta.addEnchant(Enchantment.UNBREAKING, 1, true)
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS)
                itemMeta = meta
            }
        } else {
            createLockedItem(player, ModulePermissions.LOAD)
        }
    }

    private fun createLogSettingsButton(player: Player, allowed: Boolean): ItemStack {
        return if (allowed) {
            ItemStack(Material.COMPARATOR).apply {
                val meta = itemMeta ?: return@apply
                meta.setDisplayName(messages.get(player, "module.menu.log_button.name"))
                meta.lore = messages.getList(player, "module.menu.log_button.lore")
                meta.addEnchant(Enchantment.UNBREAKING, 1, true)
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS)
                itemMeta = meta
            }
        } else {
            createLockedItem(player, ModulePermissions.SERVICES)
        }
    }

    private fun createLockedItem(player: Player, permission: String): ItemStack {
        return ItemStack(Material.RED_WOOL).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(messages.get(player, "module.shared.locked.name"))
            meta.lore = messages.getList(
                player,
                "module.shared.locked.lore",
                "permission" to permission
            )
            itemMeta = meta
        }
    }

    private fun statusText(player: Player, enabled: Boolean): String {
        return messages.get(
            player,
            if (enabled) "module.shared.status.active" else "module.shared.status.disabled"
        )
    }
}
