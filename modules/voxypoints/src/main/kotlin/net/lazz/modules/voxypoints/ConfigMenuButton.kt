package net.lazz.modules.voxypoints

import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.menu.`interface`.ModuleMenuButton
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.voxypoints.menu.ConfigOptionsMenu
import net.lazz.modules.voxypoints.service.VoxyPointsApi
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack

class ConfigMenuButton(
    private val api: VoxyPointsApi,
    private val messages: VoxyPointsMessages
) : ModuleMenuButton {

    override fun slot(): Int = 12

    override fun item(player: Player, moduleId: String, manager: ModuleService): ItemStack {
        val debug = state(player, api.isDebugEnabled())
        val verbose = state(player, api.isVerboseEnabled())
        val shop = state(player, api.isShopEnabled())
        val startBalance = formatBalance(api.getStartBalance())

        return SmartInventory.createItem(
            material = Material.COMPARATOR,
            name = messages.message(player, "config_button.name"),
            lore = messages.messageList(
                player,
                "config_button.lore",
                "debug" to debug,
                "verbose" to verbose,
                "shop" to shop,
                "start_balance" to startBalance
            )
        )
    }

    override fun click(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        click: ClickType
    ) {
        ConfigOptionsMenu(messages, api).open(player, moduleId, manager)
    }

    private fun state(player: Player, enabled: Boolean): String {
        return messages.message(
            player,
            if (enabled) "config_button.state.enabled" else "config_button.state.disabled"
        )
    }

    private fun formatBalance(value: Int): String {
        return String.format(java.util.Locale.US, "%,d", value).replace(',', '.')
    }
}
