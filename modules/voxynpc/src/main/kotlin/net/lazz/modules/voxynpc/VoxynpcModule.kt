package net.lazz.modules.voxynpc

import net.lazz.core.Core
import net.lazz.core.services.module.AbstractModule
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.service.annotation.ModuleSoftDepend
import net.lazz.core.services.language.LanguageService
import net.lazz.core.services.user.UserService

@ModuleSoftDepend("voxyholograms")
class VoxynpcModule(
    plugin: Core,
    private val manager: ModuleService,
    private val userService: UserService,
    private val languageService: LanguageService
) : AbstractModule(
    plugin = plugin,
    id = "voxynpc"
) {

    private lateinit var messages: VoxynpcMessages

    override fun onEnable() {
        messages = VoxynpcMessages(id, userService, languageService)
        manager.registerMenuButton(id, ConfigMenuButton(messages))
    }
}
