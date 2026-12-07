package net.lazz.integration.optional

import net.lazz.core.Core
import net.lazz.core.services.module.AbstractModule
import net.lazz.core.services.module.service.annotation.ModuleSoftDepend

@ModuleSoftDepend("lazzpvp")
class OptionalModule(
    plugin: Core
) : AbstractModule(plugin = plugin, id = "lazzoptional") {

    override fun onEnable() {
        registerCommands(OptionalCommand())
        context.logger.info("OPTIONAL enabled pvpPresent=${net.lazz.core.services.module.api.ModuleAPI.has("lazzpvp")}")
    }
}
