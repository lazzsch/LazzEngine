package net.lazz.core.services.log

import net.lazz.core.Core
import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.diagnostics.DiagnosticsMenu
import net.lazz.core.services.diagnostics.DiagnosticsService
import net.lazz.core.services.module.ModulePermissions
import net.lazz.core.services.module.menu.ModuleMenu
import net.lazz.core.services.restart.RestartService
import net.lazz.core.services.restart.menu.RestartMenu
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.core.services.smartiventory.SmartInventorySyncRegistry
import net.lazz.core.services.task.TaskService
import net.lazz.core.services.task.menu.TaskMenu
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack

class LogMenu(private val logService: LogService) {

    private val plugin: Core = logService.plugin
    private val messages = CoreMessageResolver(plugin)

    fun open(player: Player) {
        if (!ModulePermissions.allows(player, ModulePermissions.SERVICES)) {
            player.sendMessage(
                messages.get(player, "module.shared.no_permission", "permission" to ModulePermissions.SERVICES)
            )
            return
        }

        val controls = messages.smartInventory(player)
        val restartService = plugin.services.get<RestartService>()
        val taskService = plugin.services.get<TaskService>()

        val menu = SmartInventory(
            holderName = "services",
            title = messages.get(player, "log.menu.title"),
            items = emptyList(),
            player = player,
            rows = 5,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("services"),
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

        bindToggleService(menu, player, 10, "Database", "DatabaseService", Material.CHEST)
        bindToggleService(menu, player, 12, "Geo", "GeoIPService", Material.MAP)
        bindToggleService(menu, player, 14, "Language", "LanguageService", Material.BOOK)
        bindToggleService(menu, player, 16, "Module", "ModuleService", Material.COMPARATOR)

        menu.setCustomItem(
            19,
            { createMenuServiceItem(player, "Restart", "RestartService", Material.CLOCK, "log.menu.restart_button.lore") }
        ) {
            Bukkit.getScheduler().runTask(plugin, Runnable {
                RestartMenu(restartService).open(player)
            })
        }

        bindToggleService(menu, player, 21, "Smart", "SmartInventoryService", Material.HOPPER)

        menu.setCustomItem(
            23,
            { createMenuServiceItem(player, "Task", "TaskService", Material.BLAZE_ROD, "log.menu.tasks_button.lore") }
        ) {
            Bukkit.getScheduler().runTask(plugin, Runnable {
                TaskMenu(taskService).open(player)
            })
        }

        bindToggleService(menu, player, 25, "User", "UserService", Material.NAME_TAG)

        menu.setControlItem(SmartInventory.SlotType.RIGHT, { createCoreDebugItem(player) }) {
            plugin.toggleDebug()
            SmartInventorySyncRegistry.refresh(plugin, "services")
        }

        menu.setControlItem(SmartInventory.SlotType.LEFT, { createLanguageReloadItem(player) }) {
            if (restartService.reloadLanguage()) {
                player.sendMessage(messages.get(player, "restart.menu.reload.language_success"))
            } else {
                player.sendMessage(messages.get(player, "restart.menu.reload.language_blocked"))
            }

            SmartInventorySyncRegistry.refresh(plugin, "services", "restart", "tasks", "modules")
        }

        menu.setCustomItem(
            27,
            {
                val stats = plugin.diagnosticsOrNull()?.statistics()
                val material = when {
                    (stats?.criticalIncidents ?: 0) > 0 -> Material.REDSTONE_BLOCK
                    (stats?.errorIncidents ?: 0) > 0 -> Material.ORANGE_DYE
                    (stats?.warningIncidents ?: 0) > 0 -> Material.YELLOW_DYE
                    else -> Material.EMERALD
                }
                ItemStack(material).apply {
                    val meta = itemMeta ?: return@apply
                    meta.setDisplayName(messages.get(player, "diagnostics.menu.button.name"))
                    meta.lore = listOf(
                        messages.get(player, "diagnostics.menu.button.summary"),
                        "§7Open incidents: §f${stats?.openIncidents ?: 0}",
                        "§7Degraded modules: §f${stats?.degradedModules ?: 0}",
                        "§7Unavailable services: §f${stats?.unavailableServices ?: 0}",
                        "",
                        messages.get(player, "diagnostics.menu.button.open")
                    )
                    itemMeta = meta
                }
            }
        ) {
            val target = it.whoClicked as? Player ?: return@setCustomItem
            DiagnosticsMenu(plugin.services.get<DiagnosticsService>()).open(target)
        }

        menu.open()
    }

    private fun bindToggleService(
        menu: SmartInventory,
        player: Player,
        slot: Int,
        label: String,
        prefix: String,
        material: Material
    ) {
        menu.setCustomItem(slot, { createGenericServiceItem(player, label, prefix, material) }) { click ->
            when {
                click.isLeftClick -> {
                    logService.toggleVerbose(prefix)
                    SmartInventorySyncRegistry.refresh(plugin, "services")
                }

                click.isRightClick -> {
                    logService.toggleDebug(prefix)
                    SmartInventorySyncRegistry.refresh(plugin, "services")
                }
            }
        }
    }

    private fun createCoreDebugItem(player: Player): ItemStack {
        val state = stateText(player, plugin.isDebug())

        return ItemStack(Material.PAPER).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(messages.get(player, "log.menu.core_debug_button.name"))
            meta.lore = listOf(
                messages.get(player, "log.menu.core_debug_button.lore", "state" to state)
            )
            meta.addEnchant(org.bukkit.enchantments.Enchantment.UNBREAKING, 1, true)
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS)
            itemMeta = meta
        }
    }

    private fun createLanguageReloadItem(player: Player): ItemStack {
        return ItemStack(Material.BOOK).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(messages.get(player, "restart.menu.reload.language_name"))
            meta.lore = listOf(messages.get(player, "restart.menu.reload.language_lore"))
            meta.addEnchant(org.bukkit.enchantments.Enchantment.UNBREAKING, 1, true)
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS)
            itemMeta = meta
        }
    }

    private fun createMenuServiceItem(
        player: Player,
        label: String,
        prefix: String,
        material: Material,
        loreKey: String
    ): ItemStack {
        val settings = logService.getChannel(prefix)

        return ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName("§e$label")
            meta.lore = listOf(
                messages.get(player, "log.menu.channel.verbose", "state" to stateText(player, settings.verbose)),
                messages.get(player, "log.menu.channel.debug", "state" to stateText(player, settings.debug)),
                "",
                *messages.getList(player, loreKey).toTypedArray()
            )
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS)
            itemMeta = meta
        }
    }

    private fun createGenericServiceItem(
        player: Player,
        label: String,
        prefix: String,
        material: Material
    ): ItemStack {
        val settings = logService.getChannel(prefix)

        return ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName("§e$label")
            meta.lore = listOf(
                messages.get(player, "log.menu.channel.verbose", "state" to stateText(player, settings.verbose)),
                messages.get(player, "log.menu.channel.debug", "state" to stateText(player, settings.debug)),
                "",
                messages.get(player, "log.menu.channel.left_click"),
                messages.get(player, "log.menu.channel.right_click"),
                "",
                messages.get(player, "log.menu.channel.description")
            )
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS)
            itemMeta = meta
        }
    }

    private fun stateText(player: Player, enabled: Boolean): String {
        return messages.get(
            player,
            if (enabled) "log.menu.state.on" else "log.menu.state.off"
        )
    }
}
