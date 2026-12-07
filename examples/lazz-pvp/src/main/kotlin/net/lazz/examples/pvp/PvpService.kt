package net.lazz.examples.pvp

import net.lazz.core.services.module.api.ModuleApiProvider
import net.lazz.core.services.module.api.annotation.ModuleAPI
import net.lazz.core.services.module.service.ModuleService
import net.lazz.examples.pvp.api.PvpApi
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@ModuleAPI("lazzpvp")
class PvpService : PvpApi, ModuleApiProvider<PvpApi>, ModuleService {

    override val apiKey = PvpApi.KEY

    private val combatUntil = ConcurrentHashMap<UUID, Long>()

    override fun isInCombat(playerId: UUID): Boolean {
        return combatRemainingMillis(playerId) > 0
    }

    override fun combatRemainingMillis(playerId: UUID): Long {
        val until = combatUntil[playerId] ?: return 0
        val remaining = until - System.currentTimeMillis()

        if (remaining <= 0) {
            combatUntil.remove(playerId)
            return 0
        }

        return remaining
    }

    override fun markCombat(playerId: UUID, durationMillis: Long) {
        val until = System.currentTimeMillis() + durationMillis.coerceAtLeast(0)
        combatUntil[playerId] = until
    }

    override fun clearCombat(playerId: UUID) {
        combatUntil.remove(playerId)
    }

    override fun implementationVersion(): String = "v1"

    override fun onDisable() {
        combatUntil.clear()
    }
}
