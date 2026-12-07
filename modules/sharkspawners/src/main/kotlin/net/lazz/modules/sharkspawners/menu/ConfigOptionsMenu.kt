package net.lazz.modules.sharkspawners.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.menu.ModuleDetailMenu
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.sharkspawners.service.SharkSpawnersService
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack

class ConfigOptionsMenu(
    private val service: SharkSpawnersService
) {

    companion object {
        private const val SLOT_STATUS = 10
        private const val SLOT_DEBUG = 12
        private const val SLOT_VERBOSE = 14
        private const val SLOT_RELOAD_CONFIG = 16
        private const val SLOT_RELOAD_LANG = 19
        private const val SLOT_MODE = 21
        private const val SLOT_GLOBAL = 23
        private const val SLOT_WORLDS = 25
        private const val SLOT_AREA = 28
        private const val SLOT_REMOVALS = 30
        private const val SLOT_MOBS = 32
    }

    fun open(player: Player, moduleId: String, manager: ModuleService) {
        val coreMessages = CoreMessageResolver(manager.plugin)
        val controls = coreMessages.smartInventory(player)

        val menu = SmartInventory(
            holderName = "sharkspawners_config",
            title = service.getMessage(player.uniqueId, "config_menu.title"),
            items = emptyList(),
            player = player,
            rows = 6,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "module:$moduleId"),
            backMenuAction = { ModuleDetailMenu(manager).open(player, moduleId) },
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

        registerItems(menu, player, moduleId, manager)
        menu.open()
    }

    private fun registerItems(
        menu: SmartInventory,
        player: Player,
        moduleId: String,
        manager: ModuleService
    ) {
        menu.setCustomItem(SLOT_STATUS, { buildStatusItem(player) })

        menu.setCustomItem(SLOT_DEBUG, { buildDebugItem(player) }) {
            val enabled = service.toggleDebug()
            player.sendMessage(
                service.getMessage(
                    player.uniqueId,
                    if (enabled) "config_menu.messages.debug_enabled" else "config_menu.messages.debug_disabled"
                )
            )
        }

        menu.setCustomItem(SLOT_VERBOSE, { buildVerboseItem(player) }) {
            val enabled = service.toggleVerbose()
            player.sendMessage(
                service.getMessage(
                    player.uniqueId,
                    if (enabled) "config_menu.messages.verbose_enabled" else "config_menu.messages.verbose_disabled"
                )
            )
        }

        menu.setCustomItem(SLOT_RELOAD_CONFIG, { buildReloadConfigItem(player) }) {
            if (!it.isShiftClick) {
                player.sendMessage(
                    service.getMessage(player.uniqueId, "config_menu.messages.shift_required")
                )
                return@setCustomItem
            }

            player.sendMessage(
                service.getMessage(player.uniqueId, "config_menu.messages.config_reloading")
            )

            service.reloadConfigAsync {
                player.sendMessage(
                    service.getMessage(player.uniqueId, "config_menu.messages.config_reload_success")
                )
            }
        }

        menu.setCustomItem(SLOT_RELOAD_LANG, { buildReloadLanguagesItem(player) }) {
            if (!it.isShiftClick) {
                player.sendMessage(
                    service.getMessage(player.uniqueId, "config_menu.messages.shift_required")
                )
                return@setCustomItem
            }

            player.sendMessage(
                service.getMessage(player.uniqueId, "config_menu.messages.lang_reloading")
            )

            service.reloadLanguagesAsync {
                player.sendMessage(
                    service.getMessage(player.uniqueId, "config_menu.messages.lang_reload_success")
                )
            }
        }

        menu.setCustomItem(SLOT_MODE, { buildModeItem(player) }) {
            val mode = service.toggleRemovalMode()
            player.sendMessage(
                service.getMessage(
                    player.uniqueId,
                    if (mode == SharkSpawnersService.RemovalMode.GLOBAL) {
                        "config_menu.messages.mode_global"
                    } else {
                        "config_menu.messages.mode_per_mob"
                    }
                )
            )
        }

        menu.setCustomItem(SLOT_GLOBAL, { buildGlobalItem(player) }) { click ->
            val delta = when (click.click) {
                ClickType.LEFT -> 1
                ClickType.RIGHT -> -1
                ClickType.SHIFT_LEFT -> 10
                ClickType.SHIFT_RIGHT -> -10
                else -> 0
            }

            if (delta == 0) return@setCustomItem

            val value = service.adjustGlobalPercentage(delta)
            player.sendMessage(
                service.getMessage(
                    player.uniqueId,
                    "config_menu.messages.global_changed",
                    "value" to "$value%"
                )
            )
        }

        menu.setCustomItem(SLOT_WORLDS, { buildWorldsItem(player) }) {
            WorldsMenu(service).open(player, moduleId, manager)
        }

        menu.setCustomItem(SLOT_AREA, { buildAreaItem(player) }) { click ->
            val delta = when (click.click) {
                ClickType.LEFT -> 1
                ClickType.RIGHT -> -1
                ClickType.SHIFT_LEFT -> 2
                ClickType.SHIFT_RIGHT -> -2
                else -> 0
            }

            if (delta == 0) return@setCustomItem

            val value = service.adjustRemovalChunkArea(delta)
            player.sendMessage(
                service.getMessage(
                    player.uniqueId,
                    "config_menu.messages.area_changed",
                    "area" to service.getRemovalChunkAreaLabel(),
                    "value" to "${value}x${value}"
                )
            )
        }

        menu.setCustomItem(SLOT_REMOVALS, { buildRemovalCountItem(player) }) { click ->
            val delta = when (click.click) {
                ClickType.LEFT -> 1
                ClickType.RIGHT -> -1
                ClickType.SHIFT_LEFT -> 4
                ClickType.SHIFT_RIGHT -> -4
                else -> 0
            }

            if (delta == 0) return@setCustomItem

            val value = service.adjustRemovalCountPerArea(delta)
            player.sendMessage(
                service.getMessage(
                    player.uniqueId,
                    "config_menu.messages.removals_changed",
                    "value" to value
                )
            )
        }

        menu.setCustomItem(SLOT_MOBS, { buildMobsItem(player) }) {
            MobTypesMenu(service).open(player, moduleId, manager)
        }
    }

    private fun buildStatusItem(player: Player): ItemStack {
        val mode = service.getMessage(
            player.uniqueId,
            if (service.getRemovalMode() == SharkSpawnersService.RemovalMode.GLOBAL) {
                "config_menu.mode.global"
            } else {
                "config_menu.mode.per_mob"
            }
        )

        return item(
            material = Material.PAPER,
            name = service.getMessage(player.uniqueId, "config_menu.status.name"),
            lore = service.getMessageList(
                player.uniqueId,
                "config_menu.status.lore",
                "debug" to state(player, service.isDebugEnabled()),
                "verbose" to state(player, service.isVerboseEnabled()),
                "mode" to mode,
                "global" to "${service.getGlobalPercentage()}%",
                "area" to service.getRemovalChunkAreaLabel(),
                "removals" to service.getRemovalCountPerArea(),
                "worlds" to service.getConfiguredWorlds().size,
                "mobs" to service.getSupportedMonsterTypes().size
            )
        )
    }

    private fun buildDebugItem(player: Player): ItemStack {
        val enabled = service.isDebugEnabled()

        return item(
            material = if (enabled) Material.COMPARATOR else Material.REPEATER,
            name = service.getMessage(player.uniqueId, "config_menu.debug.name"),
            lore = service.getMessageList(
                player.uniqueId,
                if (enabled) "config_menu.debug.lore.enabled" else "config_menu.debug.lore.disabled",
                "state" to state(player, enabled)
            )
        )
    }

    private fun buildVerboseItem(player: Player): ItemStack {
        val enabled = service.isVerboseEnabled()

        return item(
            material = if (enabled) Material.GLOW_INK_SAC else Material.INK_SAC,
            name = service.getMessage(player.uniqueId, "config_menu.verbose.name"),
            lore = service.getMessageList(
                player.uniqueId,
                if (enabled) "config_menu.verbose.lore.enabled" else "config_menu.verbose.lore.disabled",
                "state" to state(player, enabled)
            )
        )
    }

    private fun buildReloadConfigItem(player: Player): ItemStack {
        return item(
            material = Material.WRITABLE_BOOK,
            name = service.getMessage(player.uniqueId, "config_menu.reload_config.name"),
            lore = service.getMessageList(player.uniqueId, "config_menu.reload_config.lore")
        )
    }

    private fun buildReloadLanguagesItem(player: Player): ItemStack {
        return item(
            material = Material.ENCHANTED_BOOK,
            name = service.getMessage(player.uniqueId, "config_menu.reload_languages.name"),
            lore = service.getMessageList(player.uniqueId, "config_menu.reload_languages.lore")
        )
    }

    private fun buildModeItem(player: Player): ItemStack {
        val mode = service.getMessage(
            player.uniqueId,
            if (service.getRemovalMode() == SharkSpawnersService.RemovalMode.GLOBAL) {
                "config_menu.mode.global"
            } else {
                "config_menu.mode.per_mob"
            }
        )

        return item(
            material = Material.COMPARATOR,
            name = service.getMessage(player.uniqueId, "config_menu.mode.name"),
            lore = service.getMessageList(
                player.uniqueId,
                "config_menu.mode.lore",
                "mode" to mode
            )
        )
    }

    private fun buildGlobalItem(player: Player): ItemStack {
        return item(
            material = Material.SPAWNER,
            name = service.getMessage(player.uniqueId, "config_menu.global.name"),
            lore = service.getMessageList(
                player.uniqueId,
                "config_menu.global.lore",
                "value" to "${service.getGlobalPercentage()}%"
            )
        )
    }

    private fun buildAreaItem(player: Player): ItemStack {
        return item(
            material = Material.MAP,
            name = service.getMessage(player.uniqueId, "config_menu.area.name"),
            lore = service.getMessageList(
                player.uniqueId,
                "config_menu.area.lore",
                "area" to service.getRemovalChunkAreaLabel()
            )
        )
    }

    private fun buildRemovalCountItem(player: Player): ItemStack {
        return item(
            material = Material.HOPPER,
            name = service.getMessage(player.uniqueId, "config_menu.removals.name"),
            lore = service.getMessageList(
                player.uniqueId,
                "config_menu.removals.lore",
                "value" to service.getRemovalCountPerArea()
            )
        )
    }

    private fun buildWorldsItem(player: Player): ItemStack {
        return item(
            material = Material.GRASS_BLOCK,
            name = service.getMessage(player.uniqueId, "config_menu.worlds.name"),
            lore = service.getMessageList(
                player.uniqueId,
                "config_menu.worlds.lore",
                "count" to service.getConfiguredWorlds().size
            )
        )
    }

    private fun buildMobsItem(player: Player): ItemStack {
        return item(
            material = Material.ZOMBIE_SPAWN_EGG,
            name = service.getMessage(player.uniqueId, "config_menu.mobs.name"),
            lore = service.getMessageList(
                player.uniqueId,
                "config_menu.mobs.lore",
                "count" to service.getSupportedMonsterTypes().size
            )
        )
    }

    private fun state(player: Player, enabled: Boolean): String {
        return service.getMessage(
            player.uniqueId,
            if (enabled) "config_menu.state.enabled" else "config_menu.state.disabled"
        )
    }

    private fun item(material: Material, name: String, lore: List<String>): ItemStack {
        return SmartInventory.createItem(material, name, lore)
    }
}
