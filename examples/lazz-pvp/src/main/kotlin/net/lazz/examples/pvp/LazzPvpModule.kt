package net.lazz.examples.pvp

import net.lazz.core.Core
import net.lazz.core.services.module.AbstractModule
import net.lazz.examples.pvp.api.PvpApi
import net.lazz.examples.pvp.command.PvpCommand

class LazzPvpModule(
    plugin: Core
) : AbstractModule(plugin = plugin, id = "lazzpvp") {

    override fun onEnable() {
        // The scanner registered @ModuleAPI services before onEnable, so the typed
        // contract is already available to the module itself.
        val api = context.requireService(PvpApi::class)
        registerCommands(PvpCommand(api))
    }
}
