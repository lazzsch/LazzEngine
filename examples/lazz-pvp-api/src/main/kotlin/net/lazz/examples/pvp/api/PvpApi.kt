package net.lazz.examples.pvp.api

import net.lazz.core.services.module.api.moduleApiKey
import java.util.UUID

/**
 * Public LazzPvP contract.
 *
 * Consumers compile against `lazz-pvp-api.jar` (compileOnly). At runtime the engine
 * resolves `net.lazz.examples.pvp.api` through the LazzPvP module class loader, so both
 * sides see exactly one Class identity.
 */
interface PvpApi {

    fun isInCombat(playerId: UUID): Boolean

    fun combatRemainingMillis(playerId: UUID): Long

    fun markCombat(playerId: UUID, durationMillis: Long)

    fun clearCombat(playerId: UUID)

    /** Identifies the implementation generation for integration validation. */
    fun implementationVersion(): String

    companion object {
        val KEY = moduleApiKey<PvpApi>("lazzpvp")
    }
}
