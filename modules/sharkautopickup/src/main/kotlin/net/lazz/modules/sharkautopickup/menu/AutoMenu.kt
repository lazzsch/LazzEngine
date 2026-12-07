package net.lazz.modules.sharkautopickup.menu

import net.lazz.modules.sharkautopickup.service.AutoPickupService
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

object AutoMenu {

    fun open(player: Player, service: AutoPickupService) {
        val data = service.get(player.uniqueId)
        val inv = Bukkit.createInventory(null, 27, service.getMenuTitle(player))
        val pickupFeatureEnabled = service.isPickupFeatureEnabled()
        val sellFeatureEnabled = service.isSellFeatureEnabled()

        fun item(mat: Material, name: String, lore: List<String>): ItemStack {
            return ItemStack(mat).apply {
                val meta = itemMeta!!
                meta.setDisplayName(name)
                meta.lore = lore
                itemMeta = meta
            }
        }

        inv.setItem(11, item(
            if (pickupFeatureEnabled) Material.HOPPER else Material.BARRIER,
            service.getMessage(player.uniqueId, "menu.pickup.name"),
            if (!pickupFeatureEnabled) {
                service.getMessageList(player.uniqueId, "menu.pickup.lore.feature_disabled")
            } else if (data.pickup) {
                service.getMessageList(player.uniqueId, "menu.pickup.lore.enabled")
            } else {
                service.getMessageList(player.uniqueId, "menu.pickup.lore.disabled")
            }
        ))

        inv.setItem(15, item(
            when {
                !sellFeatureEnabled -> Material.BARRIER
                data.sell -> Material.EMERALD
                else -> Material.REDSTONE
            },
            service.getMessage(player.uniqueId, "menu.sell.name"),
            if (!sellFeatureEnabled) {
                service.getMessageList(player.uniqueId, "menu.sell.lore.feature_disabled")
            } else if (data.sell) {
                service.getMessageList(player.uniqueId, "menu.sell.lore.enabled")
            } else {
                service.getMessageList(player.uniqueId, "menu.sell.lore.disabled")
            }
        ))

        player.openInventory(inv)
    }
}
