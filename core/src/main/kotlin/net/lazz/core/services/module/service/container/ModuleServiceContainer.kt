package net.lazz.core.services.module.service.container

import net.lazz.core.injector.IServiceContainer
import net.lazz.core.registry.ServiceRegistry
import net.lazz.core.services.module.ModuleService
import kotlin.reflect.KClass

class ModuleServiceContainer(
    private val global: ServiceRegistry,
    val manager: ModuleService,
    val moduleId: String
) : IServiceContainer {

    override fun clear() = Unit

    @Volatile
    var context: net.lazz.core.services.module.ModuleContext? = null

    private fun debug(msg: String) {
        manager.logger.debug("[Module:$moduleId] $msg")
    }

    private fun error(msg: String): Nothing {
        manager.logger.error("[Module:$moduleId] $msg")
        throw IllegalStateException(msg)
    }

    override fun get(type: KClass<*>): Any {
        debug("Resolving service: ${type.simpleName}")

        // 1. Core services are always available.
        if (global.has(type)) {
            debug("Found in CORE: ${type.simpleName}")
            return global[type]
        }

        // 2. Typed service owned by a declared dependency (public contract only).
        manager.typedServices.getOrNull(type, consumer = moduleId)?.let { service ->
            debug("Found typed service: ${type.simpleName}")
            return service
        }

        // 3. Legacy named services of this module.
        val own = manager.moduleContexts[moduleId.lowercase()]?.namedServices?.values
            ?.firstOrNull { type.java.isInstance(it) }

        if (own != null) {
            debug("Found local service: ${type.simpleName}")
            return own
        }

        // 4. Legacy named services exposed by declared dependencies.
        val desc = manager.getDescription(moduleId)
            ?: error("Module description not found: $moduleId")

        desc.requirements().forEach { requirement ->
            if (!requirement.required && !manager.isEnabled(requirement.name)) {
                return@forEach
            }

            val context = manager.moduleContexts[requirement.name.lowercase()]

            if (context == null) {
                debug("Dependency '${requirement.name}' has no context loaded")
                return@forEach
            }

            val match = context.namedServices.values.firstOrNull {
                type.java.isInstance(it)
            }

            if (match != null) {
                debug("Found in dependency '${requirement.name}': ${type.simpleName}")
                return match
            }
        }

        error(
            "Service ${type.simpleName} not found in module '$moduleId'. " +
                "Checked CORE, typed services and dependencies: " +
                desc.requirements().joinToString(", ") { it.name }
        )
    }

    override fun has(type: KClass<*>): Boolean {
        if (global.has(type)) return true
        if (manager.typedServices.getOrNull(type, consumer = moduleId) != null) return true

        manager.moduleContexts[moduleId.lowercase()]?.namedServices?.values
            ?.any { type.java.isInstance(it) }
            ?.let { if (it) return true }

        val desc = manager.getDescription(moduleId) ?: return false

        return desc.requirements().any { requirement ->
            val context = manager.moduleContexts[requirement.name.lowercase()]
            context?.namedServices?.values?.any { type.java.isInstance(it) } == true
        }
    }
}
