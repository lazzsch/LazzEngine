package net.lazz.modules.sharkautopickup.menu

import net.lazz.modules.sharkautopickup.service.AutoPickupService
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent

class MenuListener(
    private val service: AutoPickupService
) : Listener {

    @EventHandler
    fun onClick(event: InventoryClickEvent) {
        val player = event.whoClicked as? Player ?: return
        if (event.view.title != service.getMenuTitle(player)) return

        event.isCancelled = true

        when (event.slot) {
            11 -> {
                if (!service.isPickupFeatureEnabled()) {
                    service.sendActionBar(player, "menu.messages.pickup_feature_disabled")
                    AutoMenu.open(player, service)
                    return
                }

                if (!player.hasPermission("sharkautopickup.auto") && !player.hasPermission("sharkautopickup.all")) {
                    player.closeInventory()
                    service.sendActionBar(player, "menu.messages.no_permission")
                    return
                }

                val enabled = service.togglePickup(player.uniqueId)
                service.sendActionBar(
                    player,
                    if (enabled) "menu.messages.pickup_enabled" else "menu.messages.pickup_disabled"
                )

                AutoMenu.open(player, service)
            }

            15 -> {
                if (!service.isSellFeatureEnabled()) {
                    service.sendActionBar(player, "menu.messages.sell_feature_disabled")
                    AutoMenu.open(player, service)
                    return
                }

                if (!player.hasPermission("sharkautopickup.sell") && !player.hasPermission("sharkautopickup.all")) {
                    player.closeInventory()
                    service.sendActionBar(player, "menu.messages.no_permission")
                    return
                }

                val sellEnabled = service.hasSell(player.uniqueId)
                val pickupEnabled = service.hasPickup(player.uniqueId)

                if (!sellEnabled) {
                    if (!pickupEnabled) {
                        service.setPickup(player.uniqueId, true)
                    }

                    service.setSell(player.uniqueId, true)
                    service.sendActionBar(player, "menu.messages.sell_enabled")
                } else {
                    service.setSell(player.uniqueId, false)
                    service.sendActionBar(player, "menu.messages.sell_disabled")
                }

                AutoMenu.open(player, service)
            }
        }
    }
}
