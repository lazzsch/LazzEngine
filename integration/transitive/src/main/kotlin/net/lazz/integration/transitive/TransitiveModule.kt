package net.lazz.integration.transitive

import net.lazz.core.Core
import net.lazz.core.services.module.AbstractModule
import net.lazz.core.services.module.service.annotation.ModuleDepend

@ModuleDepend("lazzcombat")
class TransitiveModule(
    plugin: Core
) : AbstractModule(plugin = plugin, id = "lazzt") {

    override fun onEnable() {
        context.logger.info("TRANSITIVE enabled dependency=lazzcombat")
        registerCommands(TransitiveCommand())
    }
}
