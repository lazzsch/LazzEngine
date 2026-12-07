package net.lazz.modules.moneyexample

import net.lazz.core.Core
import net.lazz.core.services.file.FileService
import net.lazz.core.services.module.AbstractModule
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.user.UserService

class MoneyexampleModule(
    plugin: Core,
    private val manager: ModuleService,
    private val userService: UserService,
    private val fileService: FileService
) : AbstractModule(plugin = plugin, id = "moneyexample") {

    override fun onEnable() {
        manager.registerMenuButton(id, ConfigMenuButton())
        registerListeners(MoneyexampleListener(userService, fileService))
        registerCommands(MoneyexampleCommand(userService))
    }

    override fun onDisable() {
        super.onDisable()
    }
}