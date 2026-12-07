package net.lazz.examples.pvp

import net.lazz.core.Core
import net.lazz.core.services.module.AbstractModule

class LazzPvpModule(
    plugin: Core
) : AbstractModule(plugin = plugin, id = "lazzpvp") {

    override fun onEnable() {
        context.logger.info("PVP bad-disable enabled")
    }

    override fun onDisable() {
        throw IllegalStateException("INTENTIONAL onDisable failure")
    }
}
