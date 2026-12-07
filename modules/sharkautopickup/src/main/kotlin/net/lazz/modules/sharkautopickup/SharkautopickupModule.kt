package net.lazz.modules.sharkautopickup

import net.lazz.core.Core
import net.lazz.core.services.file.FileService
import net.lazz.core.services.module.AbstractModule
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.language.LanguageService
import net.lazz.core.services.user.UserService
import net.lazz.modules.sharkautopickup.command.AutoCommand
import net.lazz.modules.sharkautopickup.listener.AutoPickupListener
import net.lazz.modules.sharkautopickup.menu.MenuListener
import net.lazz.modules.sharkautopickup.service.AutoPickupService

class SharkautopickupModule(
    private val core: Core,
    private val manager: ModuleService,
    private val languageService: LanguageService,
    private val userService: UserService,
    private val fileService: FileService
) : AbstractModule(
    plugin = core,
    id = "sharkautopickup"
) {

    private lateinit var service: AutoPickupService

    override fun onEnable() {
        service = AutoPickupService(core, languageService, userService, fileService)

        manager.registerMenuButton(id, ConfigMenuButton(service))

        registerPermissions(
            "sharkautopickup.all",
            "sharkautopickup.auto",
            "sharkautopickup.sell",
        )

        registerListeners(
            AutoPickupListener(core, service),
            MenuListener(service)
        )

        registerCommands(AutoCommand(userService, service))
    }
}
