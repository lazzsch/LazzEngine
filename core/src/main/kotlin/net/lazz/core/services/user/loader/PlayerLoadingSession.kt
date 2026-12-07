package net.lazz.core.services.user.loader

import net.lazz.core.Core
import net.lazz.core.util.PlayerSession
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.FoodLevelChangeEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.player.*
import org.bukkit.event.entity.EntityPickupItemEvent

class PlayerLoadingSession(
    plugin: Core,
    player: Player
) : PlayerSession(plugin, player) {

    private val initialLocation: Location = player.location.clone()
    private val wasFlying = player.allowFlight

    override fun onStart() {
        player.walkSpeed = 0.0f
        player.flySpeed = 0.0f

        if (wasFlying) {
            player.allowFlight = false
            player.isFlying = false
        }
    }

    // ================= BLOQUEIOS DE SEGURANÇA =================

    @EventHandler
    fun onDamage(e: EntityDamageEvent) {
        if (isActive() && e.entity.uniqueId == player.uniqueId) e.isCancelled = true
    }

    @EventHandler
    fun onHunger(e: FoodLevelChangeEvent) {
        if (isActive() && e.entity.uniqueId == player.uniqueId) e.isCancelled = true
    }

    @EventHandler
    fun onCommand(e: PlayerCommandPreprocessEvent) {
        if (isActive() && e.player.uniqueId == player.uniqueId) e.isCancelled = true
    }

    @EventHandler
    fun onChat(e: AsyncPlayerChatEvent) {
        if (isActive() && e.player.uniqueId == player.uniqueId) e.isCancelled = true
    }

    @EventHandler
    fun onInteract(e: PlayerInteractEvent) {
        if (isActive() && e.player.uniqueId == player.uniqueId) e.isCancelled = true
    }

    @EventHandler
    fun onInventory(e: InventoryClickEvent) {
        val p = e.whoClicked as? Player ?: return
        if (isActive() && p.uniqueId == player.uniqueId) {
            e.isCancelled = true
            p.closeInventory()
        }
    }

    @EventHandler
    fun onDrop(e: PlayerDropItemEvent) {
        if (isActive() && e.player.uniqueId == player.uniqueId) e.isCancelled = true
    }

    @EventHandler
    fun onPickup(e: EntityPickupItemEvent) {
        if (isActive() && e.entity.uniqueId == player.uniqueId) e.isCancelled = true
    }

    @EventHandler
    fun onTeleport(e: PlayerTeleportEvent) {
            if (isActive() && e.player.uniqueId == player.uniqueId && e.cause != PlayerTeleportEvent.TeleportCause.PLUGIN) {
            e.isCancelled = true
        }
    }

    // ================= MOVIMENTAÇÃO OTIMIZADA =================

    @EventHandler
    fun onMove(e: PlayerMoveEvent) {
        if (!isActive() || e.player.uniqueId != player.uniqueId) return

        val to = e.to ?: return

        if (to.distanceSquared(initialLocation) > 4.0) {
            player.teleport(initialLocation)
        }
    }

    // ================= FINALIZAÇÃO =================

    override fun onFinish() {
        player.walkSpeed = 0.2f
        player.flySpeed = 0.1f

        if (wasFlying) {
            player.allowFlight = true
            player.isFlying = true
        }
    }

    companion object {
        fun create(plugin: Core, player: Player): PlayerLoadingSession {
            return PlayerLoadingSession(plugin, player).apply { start() }
        }
    }
}
