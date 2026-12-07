package net.lazz.modules.voxynpc

import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.api.ModuleAPI
import net.lazz.core.services.module.menu.`interface`.ModuleMenuButton
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.voxynpc.menu.ConfigOptionsMenu
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack

class ConfigMenuButton(
    private val messages: VoxynpcMessages
) : ModuleMenuButton {

    override fun slot(): Int = 12

    override fun item(player: Player, moduleId: String, manager: ModuleService): ItemStack {
        val debug = state(player, ModuleAPI.callAs<Boolean>(moduleId, "isDebugEnabled") == true)
        val started = state(player, ModuleAPI.callAs<Boolean>(moduleId, "isStarted") == true)
        val npcs = ModuleAPI.callAs<Int>(moduleId, "count") ?: 0

        return SmartInventory.createItem(
            material = Material.COMPARATOR,
            name = messages.message(player, "config_button.name"),
            lore = messages.messageList(
                player,
                "config_button.lore",
                "debug" to debug,
                "started" to started,
                "npcs" to npcs
            )
        )
    }

    override fun click(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        click: ClickType
    ) {
        ConfigOptionsMenu(messages).open(player, moduleId, manager)
    }

    private fun state(player: Player, enabled: Boolean): String {
        return messages.message(
            player,
            if (enabled) "config_button.state.enabled" else "config_button.state.disabled"
        )
    }
}
