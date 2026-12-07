package net.lazz.examples.arena

import net.lazz.core.Core
import net.lazz.core.injector.Provider
import net.lazz.core.services.module.AbstractModule
import net.lazz.core.services.module.service.annotation.ModuleDepend
import net.lazz.examples.pvp.api.PvpApi

@ModuleDepend("lazzpvp")
class LazzArenaModule(
    plugin: Core,
    private val pvp: Provider<PvpApi>
) : AbstractModule(plugin = plugin, id = "lazzarena") {

    override fun onEnable() {
        val api = pvp.get()
        context.logger.debug("Arena started; PvP API type=${api.javaClass.name}")
    }

    override fun onDisable() {
        // Demonstrates engine-owned cleanup. A real arena would restore player state here.
        pvp.get().let { api ->
            plugin.server.onlinePlayers.forEach { api.clearCombat(it.uniqueId) }
        }
    }
}
