package net.lazz.modules.sharkautopickup

import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.menu.`interface`.ModuleMenuButton
import net.lazz.modules.sharkautopickup.menu.ConfigOptionsMenu
import net.lazz.modules.sharkautopickup.service.AutoPickupService
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack

class ConfigMenuButton(
    private val service: AutoPickupService
) : ModuleMenuButton {

    override fun slot(): Int = 12

    override fun item(player: Player, moduleId: String, manager: ModuleService): ItemStack {
        return ItemStack(Material.COMPARATOR).apply {
            val meta = itemMeta!!
            meta.setDisplayName(service.getMessage(player.uniqueId, "config_button.name"))
            meta.lore = service.getMessageList(
                player.uniqueId,
                "config_button.lore",
                "debug" to state(player, service.isDebugEnabled()),
                "pickup" to state(player, service.isPickupFeatureEnabled()),
                "sell" to state(player, service.isSellFeatureEnabled())
            )
            itemMeta = meta
        }
    }

    override fun click(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        click: ClickType
    ) {
        ConfigOptionsMenu(service).open(player, moduleId, manager)
    }

    private fun state(player: Player, enabled: Boolean): String {
        return service.getMessage(
            player.uniqueId,
            if (enabled) "config_button.state.enabled" else "config_button.state.disabled"
        )
    }
}
