package net.lazz.modules.otherexample

import net.lazz.core.Core
import net.lazz.core.services.module.AbstractModule
import net.lazz.core.services.module.service.annotation.ModuleSoftDepend

@ModuleSoftDepend("moneyexample")
class OtherexampleModule(
    plugin: Core
) : AbstractModule(
    plugin = plugin,
    id = "otherexample"
) {

    override fun onEnable() {
        registerCommands(OtherexampleCommand())
    }

    override fun onDisable() {
        super.onDisable()
    }
}