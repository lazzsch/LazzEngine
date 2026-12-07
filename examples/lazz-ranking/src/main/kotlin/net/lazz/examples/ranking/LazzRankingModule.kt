package net.lazz.examples.ranking

import net.lazz.core.Core
import net.lazz.core.injector.Provider
import net.lazz.core.services.module.AbstractModule
import net.lazz.core.services.module.service.annotation.ModuleDepend
import net.lazz.examples.pvp.api.PvpApi

@ModuleDepend("lazzpvp")
class LazzRankingModule(
    plugin: Core,
    private val pvp: Provider<PvpApi>
) : AbstractModule(plugin = plugin, id = "lazzranking") {

    override fun onEnable() {
        val api = pvp.get()

        // Engine-owned task: cancelled automatically on disable/unload.
        trackTask(
            plugin.server.scheduler.runTaskTimer(
                plugin,
                Runnable {
                    context.logger.debug(
                        "Ranking tick; combat service available for players in combat"
                    )
                },
                20L,
                20L * 60L
            )
        )

        context.logger.debug("Ranking attached to PvP API: ${api.javaClass.name}")
    }
}
