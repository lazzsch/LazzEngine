package net.lazz.core.api

import net.lazz.api.ModuleManager
import net.lazz.api.module.Module
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.model.ModuleModel

/**
 * Bridges a module built against the public API into the Core's internal module model.
 * The API object remains the owner of listeners/commands/resources through its
 * Core-provided ModuleContext.
 */
class ApiModuleBridge(
    val delegate: Module,
    val context: net.lazz.core.services.module.ModuleContext
) : ModuleModel {

    override val id: String = delegate.id

    override fun onLoad() = delegate.onLoad()

    override fun onEnable() = delegate.onEnable()

    override fun onDisable() = delegate.onDisable()
}

class ApiModuleManagerAdapter(
    private val manager: ModuleService
) : ModuleManager {

    override fun isEnabled(id: String): Boolean = manager.isEnabled(id)

    override fun isLoaded(id: String): Boolean = manager.isLoaded(id)

    override fun <T : Any> serviceOrNull(contract: Class<T>, consumer: String?): T? {
        return manager.typedServices.getOrNull(contract, consumer)
    }

    override fun healthReport(): String = manager.healthReport()
}
