package net.lazz.modules.voxynpc.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.api.ModuleAPI
import net.lazz.core.services.module.menu.ModuleDetailMenu
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.core.services.smartiventory.SmartInventorySyncRegistry
import net.lazz.modules.voxynpc.VoxynpcMessages
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

class ConfigOptionsMenu(
    private val messages: VoxynpcMessages
) {

    companion object {
        private const val SLOT_STATUS = 22
        private const val SLOT_DEBUG = 12
        private const val SLOT_REFRESH = 16
    }

    fun open(player: Player, moduleId: String, manager: ModuleService) {
        val controls = CoreMessageResolver(manager.plugin).smartInventory(player)

        val menu = SmartInventory(
            holderName = "voxynpc_config",
            title = messages.message(player, "config_menu.title"),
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
        renderMenu(menu, player, moduleId)
        menu.open()
    }

    private fun registerItems(
        menu: SmartInventory,
        player: Player,
        moduleId: String,
        manager: ModuleService
    ) {
        menu.setCustomItem(SLOT_STATUS, { buildStatusItem(player, moduleId) })

        menu.setCustomItem(SLOT_DEBUG, { buildDebugItem(player, moduleId) }) {
            val enabled = ModuleAPI.callAs<Boolean>(moduleId, "toggleDebug") == true

            player.sendMessage(
                messages.message(
                    player,
                    if (enabled) "config_menu.messages.debug_enabled" else "config_menu.messages.debug_disabled"
                )
            )

            refreshMenus(manager, moduleId)
            renderMenu(menu, player, moduleId)
        }

        menu.setCustomItem(SLOT_REFRESH, { buildRefreshItem(player) }) {
            player.sendMessage(messages.message(player, "config_menu.messages.refreshing"))

            val count = ModuleAPI.callAs<Int>(moduleId, "refreshVisibility") ?: 0

            player.sendMessage(
                messages.message(
                    player,
                    "config_menu.messages.refresh_success",
                    "count" to count
                )
            )

            refreshMenus(manager, moduleId)
            renderMenu(menu, player, moduleId)
        }
    }

    private fun renderMenu(
        menu: SmartInventory,
        player: Player,
        moduleId: String
    ) {
        menu.updateItem(SLOT_STATUS, buildStatusItem(player, moduleId))
        menu.updateItem(SLOT_DEBUG, buildDebugItem(player, moduleId))
        menu.updateItem(SLOT_REFRESH, buildRefreshItem(player))
    }

    private fun buildStatusItem(
        player: Player,
        moduleId: String
    ): ItemStack {
        val debug = state(player, ModuleAPI.callAs<Boolean>(moduleId, "isDebugEnabled") == true)
        val started = state(player, ModuleAPI.callAs<Boolean>(moduleId, "isStarted") == true)
        val npcs = ModuleAPI.callAs<Int>(moduleId, "count") ?: 0

        return item(
            material = Material.PAPER,
            name = messages.message(player, "config_menu.status.name"),
            lore = messages.messageList(
                player,
                "config_menu.status.lore",
                "debug" to debug,
                "started" to started,
                "npcs" to npcs
            )
        )
    }

    private fun buildDebugItem(
        player: Player,
        moduleId: String
    ): ItemStack {
        val enabled = ModuleAPI.callAs<Boolean>(moduleId, "isDebugEnabled") == true

        return item(
            material = if (enabled) Material.COMPARATOR else Material.REPEATER,
            name = messages.message(player, "config_menu.debug.name"),
            lore = messages.messageList(
                player,
                if (enabled) "config_menu.debug.lore.enabled" else "config_menu.debug.lore.disabled",
                "state" to state(player, enabled)
            )
        )
    }

    private fun buildRefreshItem(player: Player): ItemStack {
        return item(
            material = Material.CLOCK,
            name = messages.message(player, "config_menu.refresh.name"),
            lore = messages.messageList(player, "config_menu.refresh.lore")
        )
    }

    private fun refreshMenus(
        manager: ModuleService,
        moduleId: String
    ) {
        SmartInventorySyncRegistry.refresh(manager.plugin, "modules")
        SmartInventorySyncRegistry.refresh(manager.plugin, "module:$moduleId")
    }

    private fun state(player: Player, enabled: Boolean): String {
        return messages.message(
            player,
            if (enabled) "config_menu.state.enabled" else "config_menu.state.disabled"
        )
    }

    private fun item(
        material: Material,
        name: String,
        lore: List<String>
    ): ItemStack {
        return ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(name)
            meta.lore = lore
            itemMeta = meta
        }
    }
}
