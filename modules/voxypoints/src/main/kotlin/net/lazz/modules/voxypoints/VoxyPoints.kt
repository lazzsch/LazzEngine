package net.lazz.modules.voxypoints

import net.lazz.core.Core
import net.lazz.core.services.file.FileService
import net.lazz.core.services.language.LanguageService
import net.lazz.core.services.module.AbstractModule
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.api.ModuleAPI
import net.lazz.core.services.module.service.annotation.ModuleSoftDepend
import net.lazz.core.services.user.UserService
import net.lazz.modules.voxypoints.command.VoxyPointsCommand
import net.lazz.modules.voxypoints.command.VoxyPointsShopCommand
import net.lazz.modules.voxypoints.service.PointsManager
import net.lazz.modules.voxypoints.service.PointsShopManager
import net.lazz.modules.voxypoints.service.VoxyPointsApi
import net.lazz.modules.voxypoints.service.VoxyPointsSettingsService

@ModuleSoftDepend("voxynpc")
class VoxyPoints(
    core: Core,
    private val manager: ModuleService,
    private val userService: UserService,
    private val languageService: LanguageService,
    private val fileService: FileService
) : AbstractModule(
    plugin = core,
    id = "voxypoints"
) {

    private lateinit var settings: VoxyPointsSettingsService
    private lateinit var messages: VoxyPointsMessages
    private lateinit var pointsManager: PointsManager
    private lateinit var shopManager: PointsShopManager
    private lateinit var api: VoxyPointsApi

    override fun onEnable() {
        settings = VoxyPointsSettingsService(
            plugin = plugin,
            languageService = languageService,
            fileService = fileService
        )
        messages = VoxyPointsMessages(id, userService, languageService)
        pointsManager = PointsManager(userService)
        shopManager = PointsShopManager(
            plugin = plugin,
            userService = userService,
            settings = settings,
            pointsManager = pointsManager,
            messages = messages
        )
        api = VoxyPointsApi(plugin, settings, shopManager)

        ModuleAPI.registerGlobal(VoxyPointsApi.KEY, api, id)
        manager.registerMenuButton(id, ConfigMenuButton(api, messages))

        plugin.server.scheduler.runTask(plugin, Runnable {
            shopManager.reloadAll()
        })

        registerPermissions(
            "voxypoints.use",
            "voxypoints.admin",
            "voxypoints.shop"
        )

        registerCommands(
            VoxyPointsCommand(userService, pointsManager, shopManager, messages),
            VoxyPointsShopCommand(shopManager, messages)
        )
    }

    override fun onDisable() {
        if (::shopManager.isInitialized) {
            shopManager.shutdown()
        }

        super.onDisable()
    }
}
