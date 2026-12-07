package net.lazz.core.services.restart.menu

import net.lazz.core.Core
import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.log.LogMenu
import net.lazz.core.services.restart.RestartService
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.core.services.smartiventory.SmartInventorySyncRegistry
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack

class RestartMenu(
    private val restartService: RestartService
) {

    private val plugin: Core = restartService.plugin
    private val messages = CoreMessageResolver(plugin)

    fun open(player: Player) {
        val controls = messages.smartInventory(player)

        val menu = SmartInventory(
            holderName = "restart_menu",
            title = messages.get(player, "restart.menu.title"),
            items = emptyList(),
            player = player,
            rows = 6,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("restart"),
            backMenuAction = { LogMenu(restartService.plugin.logService).open(player) },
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

        fun infoItem(): ItemStack {
            val nextRestart = restartService.getNextScheduledRestart()
            val nextText = nextRestart?.let {
                messages.get(
                    player,
                    "restart.menu.next_restart",
                    "value" to it.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm"))
                )
            } ?: messages.get(player, "restart.menu.next_restart_empty")

            return createItem(
                Material.CLOCK,
                messages.get(player, "restart.menu.info.name"),
                listOf(
                    messages.get(
                        player,
                        "restart.menu.info.auto",
                        "state" to stateText(player, restartService.isAutoRestartEnabled())
                    ),
                    messages.get(
                        player,
                        "restart.menu.info.mode",
                        "state" to if (restartService.isLobbyMode()) {
                            messages.get(player, "restart.menu.state.lobby")
                        } else {
                            messages.get(player, "restart.menu.state.kick")
                        }
                    ),
                    messages.get(
                        player,
                        "restart.menu.info.count",
                        "count" to restartService.getRestartTimes().size
                    ),
                    messages.get(
                        player,
                        "restart.menu.info.lock",
                        "value" to restartService.getJoinLockSeconds()
                    ),
                    messages.get(
                        player,
                        "restart.menu.info.delay",
                        "value" to restartService.getPostEmptyDelaySeconds()
                    ),
                    nextText
                )
            )
        }

        fun forceItem(): ItemStack {
            return createItem(
                Material.TNT,
                messages.get(player, "restart.menu.force.name"),
                listOf(
                    messages.get(player, "restart.menu.force.lore"),
                    "",
                    messages.get(player, "restart.menu.confirm_shift")
                )
            )
        }

        fun toggleItem(): ItemStack {
            return createItem(
                if (restartService.isAutoRestartEnabled()) Material.LIME_DYE else Material.RED_DYE,
                messages.get(player, "restart.menu.toggle.name"),
                listOf(
                    messages.get(
                        player,
                        "restart.menu.toggle.lore",
                        "state" to stateText(player, restartService.isAutoRestartEnabled())
                    )
                )
            )
        }

        fun manageItem(): ItemStack {
            return createItem(
                Material.CHEST,
                messages.get(player, "restart.menu.manage.name"),
                listOf(
                    messages.get(player, "restart.menu.manage.lore"),
                    "",
                    messages.get(
                        player,
                        "restart.menu.manage.count",
                        "count" to restartService.getRestartTimes().size
                    )
                )
            )
        }

        fun createItemButton(): ItemStack {
            return createItem(
                Material.EMERALD,
                messages.get(player, "restart.menu.create.name"),
                listOf(messages.get(player, "restart.menu.create.lore"))
            )
        }

        fun modeItem(): ItemStack {
            val mode = if (restartService.isLobbyMode()) {
                messages.get(player, "restart.menu.state.lobby")
            } else {
                messages.get(player, "restart.menu.state.kick")
            }

            return createItem(
                Material.COMPARATOR,
                messages.get(player, "restart.menu.mode.name"),
                listOf(
                    messages.get(player, "restart.menu.mode.lore", "state" to mode),
                    "",
                    messages.get(player, "restart.menu.mode.hint")
                )
            )
        }

        menu.setCustomItem(4, { infoItem() })

        menu.setCustomItem(19, { toggleItem() }) {
            restartService.toggleAutoRestart()
            SmartInventorySyncRegistry.refresh(plugin, "restart")
        }

        menu.setCustomItem(21, { forceItem() }) { click ->
            if (!click.isShiftClick) {
                player.sendMessage(messages.get(player, "restart.menu.force.confirm"))
                return@setCustomItem
            }

            if (!restartService.forceRestart()) {
                player.sendMessage(messages.get(player, "restart.menu.force.running"))
                return@setCustomItem
            }

            player.sendMessage(messages.get(player, "restart.menu.force.started"))
            SmartInventorySyncRegistry.refresh(plugin, "restart")
        }

        menu.setCustomItem(23, { manageItem() }) {
            RestartSchedulesMenu(restartService).open(player)
        }

        menu.setCustomItem(25, { createItemButton() }) {
            RestartCreateMenu(restartService).open(player)
        }

        menu.setCustomItem(31, { modeItem() }) {
            restartService.toggleFinalActionMode()
            SmartInventorySyncRegistry.refresh(plugin, "restart")
        }

        menu.setControlItem(SmartInventory.SlotType.LEFT_1, { reloadConfigItem(player) }) {
            if (restartService.reload()) {
                player.sendMessage(messages.get(player, "restart.menu.reload.success"))
            } else {
                player.sendMessage(messages.get(player, "restart.menu.reload.blocked"))
            }

            SmartInventorySyncRegistry.refresh(plugin, "restart")
        }

        menu.open()
    }

    private fun createItem(material: Material, name: String, lore: List<String>): ItemStack {
        return ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(name)
            meta.lore = lore
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS)
            itemMeta = meta
        }
    }

    private fun reloadConfigItem(player: Player): ItemStack {
        return createItem(
            Material.BLAZE_POWDER,
            messages.get(player, "restart.menu.reload.name"),
            listOf(messages.get(player, "restart.menu.reload.lore"))
        )
    }

    private fun stateText(player: Player, enabled: Boolean): String {
        return messages.get(
            player,
            if (enabled) "restart.menu.state.on" else "restart.menu.state.off"
        )
    }
}
