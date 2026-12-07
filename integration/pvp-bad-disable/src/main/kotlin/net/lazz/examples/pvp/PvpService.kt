package net.lazz.examples.pvp

import net.lazz.core.services.module.api.ModuleApiProvider
import net.lazz.core.services.module.api.annotation.ModuleAPI
import net.lazz.examples.pvp.api.PvpApi
import java.util.UUID

@ModuleAPI("lazzpvp")
class PvpService : PvpApi, ModuleApiProvider<PvpApi> {
    override val apiKey = PvpApi.KEY
    override fun isInCombat(playerId: UUID): Boolean = false
    override fun combatRemainingMillis(playerId: UUID): Long = 0
    override fun markCombat(playerId: UUID, durationMillis: Long) {}
    override fun clearCombat(playerId: UUID) {}
    override fun implementationVersion(): String = "bad-disable"
}
