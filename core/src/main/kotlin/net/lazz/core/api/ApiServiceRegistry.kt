package net.lazz.core.api

import net.lazz.api.LazzEngine
import net.lazz.core.Core
import net.lazz.core.services.file.FileService
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.user.UserService

/**
 * Wires the public API adapters to the native services that stay inside the Core.
 * Nothing in this object moves lifecycle ownership away from the Core.
 */
object ApiServiceRegistry {

    fun registerEngine(plugin: Core) {
        plugin.services.register(LazzEngine::class, plugin)
    }

    fun registerAdapters(
        plugin: Core,
        fileService: FileService,
        userService: UserService,
        manager: ModuleService
    ) {
        plugin.services.register(
            net.lazz.api.service.FileServiceApi::class,
            ApiFileServiceAdapter(fileService)
        )
        plugin.services.register(
            net.lazz.api.service.UserServiceApi::class,
            ApiUserServiceAdapter(userService)
        )
        plugin.services.register(
            net.lazz.api.ModuleManager::class,
            ApiModuleManagerAdapter(manager)
        )
        plugin.services.register(
            net.lazz.api.service.ModuleServiceApi::class,
            ApiModuleServiceAdapter(manager)
        )
    }
}

private class ApiModuleServiceAdapter(
    private val manager: ModuleService
) : net.lazz.api.service.ModuleServiceApi {
    override fun isEnabled(id: String): Boolean = manager.isEnabled(id)
    override fun isLoaded(id: String): Boolean = manager.isLoaded(id)
    override fun healthReport(): String = manager.healthReport()
}
