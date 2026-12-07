package net.lazz.examples.combat

import net.lazz.core.Core
import net.lazz.core.injector.Provider
import net.lazz.core.services.module.AbstractModule
import net.lazz.core.services.module.service.annotation.ModuleDepend
import net.lazz.examples.pvp.api.PvpApi

@ModuleDepend("lazzpvp")
class LazzCombatModule(
    plugin: Core,
    private val pvp: Provider<PvpApi>
) : AbstractModule(plugin = plugin, id = "lazzcombat") {

    override fun onEnable() {
        registerListeners(CombatListener(pvp.get()))
    }
}
