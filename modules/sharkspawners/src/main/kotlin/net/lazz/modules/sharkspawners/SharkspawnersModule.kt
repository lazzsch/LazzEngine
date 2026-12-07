package net.lazz.modules.sharkspawners

import net.lazz.core.Core
import net.lazz.core.services.file.FileService
import net.lazz.core.services.language.LanguageService
import net.lazz.core.services.module.AbstractModule
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.task.TaskService
import net.lazz.core.services.user.UserService
import net.lazz.modules.sharkspawners.listener.SpawnerChunkListener
import net.lazz.modules.sharkspawners.service.SharkSpawnersService

class SharkspawnersModule(
    plugin: Core,
    private val manager: ModuleService,
    private val languageService: LanguageService,
    private val userService: UserService,
    private val fileService: FileService,
    private val taskService: TaskService
) : AbstractModule(
    plugin = plugin,
    id = "sharkspawners"
) {

    private lateinit var service: SharkSpawnersService

    override fun onEnable() {
        service = SharkSpawnersService(
            plugin = plugin,
            languageService = languageService,
            userService = userService,
            fileService = fileService,
            taskService = taskService
        )

        service.start()

        manager.registerMenuButton(id, ConfigMenuButton(service))

        registerPermissions(
            "sharkspawners.admin",
            "sharkspawners.debug",
            "sharkspawners.verbose",
            "sharkspawners.worlds",
            "sharkspawners.mobs"
        )

        registerListeners(
            SpawnerChunkListener(service)
        )
    }

    override fun onDisable() {
        if (::service.isInitialized) {
            service.shutdown()
        }

        super.onDisable()
    }
}
