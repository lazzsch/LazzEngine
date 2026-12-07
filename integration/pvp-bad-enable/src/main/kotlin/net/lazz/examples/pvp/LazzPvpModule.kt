package net.lazz.examples.pvp

import net.lazz.core.Core
import net.lazz.core.services.module.AbstractModule

class LazzPvpModule(
    plugin: Core
) : AbstractModule(plugin = plugin, id = "lazzpvp") {

    override fun onEnable() {
        throw IllegalStateException("INTENTIONAL onEnable failure")
    }
}
