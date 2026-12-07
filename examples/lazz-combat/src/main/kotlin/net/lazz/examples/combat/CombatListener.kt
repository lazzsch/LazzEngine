package net.lazz.examples.combat

import net.lazz.examples.pvp.api.PvpApi
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.entity.Player

class CombatListener(
    private val pvp: PvpApi
) : Listener {

    @EventHandler(ignoreCancelled = true)
    fun onDamage(event: EntityDamageByEntityEvent) {
        val attacker = event.damager as? Player ?: return
        val victim = event.entity as? Player ?: return

        pvp.markCombat(attacker.uniqueId, COMBAT_MILLIS)
        pvp.markCombat(victim.uniqueId, COMBAT_MILLIS)
    }

    companion object {
        private const val COMBAT_MILLIS = 15_000L
    }
}
