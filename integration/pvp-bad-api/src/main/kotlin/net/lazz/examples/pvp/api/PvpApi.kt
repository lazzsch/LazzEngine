package net.lazz.examples.pvp.api

import net.lazz.core.services.module.api.moduleApiKey
import java.util.UUID

interface PvpApi {
    fun isInCombat(playerId: UUID): Boolean
    fun combatRemainingMillis(playerId: UUID): Long
    fun markCombat(playerId: UUID, durationMillis: Long)
    fun clearCombat(playerId: UUID)

    companion object {
        val KEY = moduleApiKey<PvpApi>("lazzpvp")
    }
}
