package net.lazz.core.services.module.service.injector

import net.lazz.core.injector.Provider
import net.lazz.core.services.module.model.ModuleModel
import net.lazz.core.services.module.service.container.ModuleServiceContainer
import net.lazz.core.registry.ServiceRegistry
import org.bukkit.plugin.java.JavaPlugin
import java.lang.reflect.Constructor
import java.lang.reflect.ParameterizedType

object ModuleDependencyInjector {

    fun <T : Any> create(
        clazz: Class<T>,
        container: ModuleServiceContainer,
        module: ModuleModel? = null
    ): T {

        val manager = container.manager
        val moduleId = container.moduleId
        val plugin = manager.plugin

        fun debug(msg: String) {
            manager.logger.debug("[Module:$moduleId] $msg")
        }

        fun error(msg: String): Nothing {
            manager.logger.error("[Module:$moduleId] $msg")
            throw IllegalStateException(msg)
        }

        fun resolve(param: Class<*>): Any {
            return when {
                param == ModuleModel::class.java -> {
                    module ?: error("ModuleModel not available for ${clazz.simpleName}")
                }
                param == JavaPlugin::class.java -> plugin
                param == net.lazz.api.LazzEngine::class.java -> plugin
                param == net.lazz.api.module.ModuleContext::class.java -> {
                    container.context ?: error("ModuleContext not available for ${clazz.simpleName}")
                }
                param == net.lazz.api.service.TaskServiceApi::class.java &&
                    container.context != null && ServiceRegistry.has(param.kotlin) -> {
                    container.context!!.taskServiceForModule(ServiceRegistry[param.kotlin])
                }
                container.has(param.kotlin) -> container.get(param.kotlin)
                ServiceRegistry.has(param.kotlin) -> ServiceRegistry[param.kotlin]
                else -> error(
                    "Dependency not found: ${param.simpleName} in ${clazz.simpleName}. " +
                        "Make sure it is registered in ModuleServiceContainer or ServiceRegistry."
                )
            }
        }

        fun canResolve(param: Class<*>): Boolean {
            return when {
                param == ModuleModel::class.java -> module != null
                param == JavaPlugin::class.java -> true
                param == net.lazz.api.LazzEngine::class.java -> true
                param == net.lazz.api.module.ModuleContext::class.java -> container.context != null
                param == Provider::class.java -> true
                param == net.lazz.api.injector.Provider::class.java -> true
                container.has(param.kotlin) -> true
                ServiceRegistry.has(param.kotlin) -> true
                else -> false
            }
        }

        @Suppress("UNCHECKED_CAST")
        val constructors = clazz.declaredConstructors
            .filterIsInstance<Constructor<T>>()
            .filterNot { it.isSynthetic }
            .sortedByDescending { it.parameterCount }

        val resolvableConstructors = constructors.filter { constructor ->
            constructor.parameterTypes.all { param ->
                if (param == Provider::class.java) true else canResolve(param)
            }
        }

        val constructor = resolvableConstructors.firstOrNull()
            ?: error("No injectable constructor found for ${clazz.simpleName}")

        if (
            resolvableConstructors.size > 1 &&
            resolvableConstructors[0].parameterCount == resolvableConstructors[1].parameterCount
        ) {
            error("Ambiguous injectable constructors found for ${clazz.simpleName}")
        }

        val start = System.currentTimeMillis()

        debug("Creating instance: ${clazz.simpleName}")

        val parameters = constructor.parameters
        val types = constructor.parameterTypes

        val params = types.mapIndexed { index, param ->

            when {
                param == ModuleModel::class.java -> {
                    debug("Injecting ModuleModel")
                    resolve(param)
                }

                param == JavaPlugin::class.java -> {
                    debug("Injecting JavaPlugin")
                    resolve(param)
                }

                param == net.lazz.api.LazzEngine::class.java -> {
                    debug("Injecting LazzEngine")
                    resolve(param)
                }

                param == net.lazz.api.module.ModuleContext::class.java -> {
                    debug("Injecting ModuleContext")
                    resolve(param)
                }

                param == Provider::class.java -> {
                    val generic = parameters[index].parameterizedType as? ParameterizedType
                        ?: error("Provider<T> without generic type in ${clazz.simpleName}")

                    val actual = generic.actualTypeArguments.firstOrNull() as? Class<*>
                        ?: error("Provider<T> type is not a class in ${clazz.simpleName}")

                    debug("Injecting lazy Provider<${actual.simpleName}>")
                    Provider { resolve(actual) }
                }

                param == net.lazz.api.injector.Provider::class.java -> {
                    val generic = parameters[index].parameterizedType as? ParameterizedType
                        ?: error("Provider<T> without generic type in ${clazz.simpleName}")

                    val actual = generic.actualTypeArguments.firstOrNull() as? Class<*>
                        ?: error("Provider<T> type is not a class in ${clazz.simpleName}")

                    debug("Injecting lazy API Provider<${actual.simpleName}>")
                    net.lazz.api.injector.Provider { resolve(actual) }
                }

                container.has(param.kotlin) -> {
                    debug("Injecting module service: ${param.simpleName}")
                    resolve(param)
                }

                ServiceRegistry.has(param.kotlin) -> {
                    debug("Injecting core service: ${param.simpleName}")
                    resolve(param)
                }

                else -> error("Dependency not found: ${param.simpleName} in ${clazz.simpleName}")
            }
        }.toTypedArray()

        constructor.isAccessible = true

        val instance = try {
            constructor.newInstance(*params) as T
        } catch (ex: Exception) {
            val cause = ex.cause ?: ex
            error("Failed to instantiate ${clazz.simpleName}: ${cause.message}")
        }

        val duration = System.currentTimeMillis() - start

        debug("Instantiated: ${clazz.simpleName} (${duration}ms)")

        return instance
    }
}
