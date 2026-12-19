package net.lazz.core.services.module

import net.lazz.core.Core
import net.lazz.core.services.log.ServiceLogger
import net.lazz.core.services.module.runtime.ModuleResourceRegistry
import net.lazz.core.services.module.runtime.ModuleServiceRegistry
import net.lazz.core.services.module.service.ModuleService as ModuleLifecycleContract
import net.lazz.core.services.module.service.command.ModuleCommandRegistry
import kotlin.reflect.KClass
import java.util.concurrent.CompletionStage

class ModuleContext(
    val plugin: Core,
    override val moduleId: String
) : net.lazz.api.module.ModuleContext {

    override val logger = ServiceLogger(plugin.logService, moduleId, moduleId)

    override val engine: net.lazz.api.LazzEngine
        get() = plugin

    override val diagnostics: net.lazz.api.diagnostics.DiagnosticsApi
        get() = plugin.diagnosticsScope(
            moduleId = moduleId,
            moduleVersion = runCatching {
                plugin.services.getOrNull<net.lazz.core.services.module.ModuleService>()
                    ?.getDescription(moduleId)?.version
            }.getOrNull(),
            track = { name, resource -> trackResource(name, resource) }
        )

    val namedServices = mutableMapOf<String, Any>()
    val commandRegistry = ModuleCommandRegistry(plugin, moduleId)
    override val commands: net.lazz.api.command.CommandRegistry =
        net.lazz.core.api.ApiCommandRegistryAdapter(commandRegistry)
    private val registeredPermissions = linkedSetOf<String>()

    @Volatile
    private var resourceRegistry = ModuleResourceRegistry(moduleId)

    val resources: ModuleResourceRegistry
        get() = resourceRegistry

    /** Typed service registry shared by all modules (owner/generation enforced). */
    val services: ModuleServiceRegistry
        get() = plugin.services.get<net.lazz.core.services.module.ModuleService>().typedServices

    fun <T : Any> registerService(contract: KClass<T>, implementation: T) {
        val manager = plugin.services.get<net.lazz.core.services.module.ModuleService>()
        val version = manager.getDescription(moduleId)?.version ?: "0.0.0"
        services.register(contract, implementation, moduleId, version, manager.generationOf(moduleId))
    }

    fun taskServiceForModule(native: net.lazz.api.service.TaskServiceApi): net.lazz.api.service.TaskServiceApi {
        val version = runCatching {
            plugin.services.getOrNull<net.lazz.core.services.module.ModuleService>()
                ?.getDescription(moduleId)?.version
        }.getOrNull()
        return ModuleTaskServiceAdapter(plugin, moduleId, version, native)
    }

    override fun <T : Any> requireService(contract: KClass<T>): T {
        return if (services.isRegistered(contract.java)) {
            services.require(contract, consumer = moduleId)
        } else {
            engine.requireService(contract)
        }
    }

    override fun <T : Any> requireService(key: net.lazz.api.service.ModuleApiKey<T>): T {
        return if (services.isRegistered(key.type.java)) {
            services.require(key.type, consumer = moduleId)
        } else {
            engine.requireService(key.type)
        }
    }

    override fun <T : Any> getServiceOrNull(contract: KClass<T>): T? {
        return if (services.isRegistered(contract.java)) {
            services.getOrNull(contract, consumer = moduleId)
        } else {
            engine.serviceOrNull(contract)
        }
    }

    override fun <T : Any, R> withService(type: Class<T>, operation: (T) -> R): R {
        if (services.isRegistered(type)) return services.withLease(type, consumer = moduleId, block = operation)
        val native = engine.serviceOrNull(type.kotlin)
            ?: throw net.lazz.core.services.module.runtime.ServiceUnavailableException("Service ${type.name} is not registered")
        return operation(native)
    }

    override fun <T : Any, R> withServiceAsync(
        type: Class<T>,
        operation: (T) -> CompletionStage<R>
    ): CompletionStage<R> {
        if (services.isRegistered(type)) return services.withLeaseAsync(type, consumer = moduleId, block = operation)
        val native = engine.serviceOrNull(type.kotlin)
            ?: throw net.lazz.core.services.module.runtime.ServiceUnavailableException("Service ${type.name} is not registered")
        return operation(native)
    }

    override fun serviceLeases(): List<net.lazz.api.module.ServiceLeaseInfo> = services.snapshot().map {
        net.lazz.api.module.ServiceLeaseInfo(
            contract = it.contract,
            owner = it.owner,
            version = it.version,
            generation = it.generation,
            state = it.state.name,
            activeLeases = it.activeLeases
        )
    }

    override fun createSmartInventory(
        holderName: String,
        title: String,
        player: org.bukkit.entity.Player,
        items: List<org.bukkit.inventory.ItemStack>,
        paginated: Boolean,
        rows: Int,
        syncChannels: Set<String>
    ): net.lazz.api.service.SmartInventoryApi {
        val service = engine.requireService(net.lazz.api.service.SmartInventoryServiceApi::class)
        return service.create(moduleId, holderName, title, player, items, paginated, rows, syncChannels)
    }

    override fun <T : Any> registerUserDataProvider(
        id: String,
        dataType: Class<T>,
        provider: net.lazz.api.service.UserDataProviderApi<T>
    ): AutoCloseable {
        val type = dataType.kotlin
        val implementation = object : net.lazz.core.services.user.data.UserDataProvider<T> {
            override fun load(
                uuid: java.util.UUID,
                global: net.lazz.core.services.user.repository.adapter.DataDocument,
                server: net.lazz.core.services.user.repository.adapter.DataDocument
            ): T = provider.load(
                uuid,
                net.lazz.core.api.ApiDataDocumentAdapter(global),
                net.lazz.core.api.ApiDataDocumentAdapter(server)
            )

            override fun save(
                user: net.lazz.core.services.user.User,
                data: T,
                global: net.lazz.core.services.user.repository.adapter.DataDocument,
                server: net.lazz.core.services.user.repository.adapter.DataDocument
            ) = provider.save(
                net.lazz.core.api.ApiUserAdapter(user), data,
                net.lazz.core.api.ApiDataDocumentAdapter(global),
                net.lazz.core.api.ApiDataDocumentAdapter(server)
            )
        }
        net.lazz.core.services.user.data.UserDataProviderRegistry.register(id, type, implementation, moduleId)
        plugin.services.get<net.lazz.core.services.user.UserService>()
            .applyProviderToAll(type, implementation, id).join()
        val registration = AutoCloseable {
            plugin.services.get<net.lazz.core.services.user.UserService>()
                .removeProviderFromAll(type, implementation, id).join()
            net.lazz.core.services.user.data.UserDataProviderRegistry.unregister(id, moduleId)
        }
        return trackResource("user-data-provider-${id.lowercase()}", registration)
    }

    override fun <T : AutoCloseable> trackResource(name: String, resource: T): T {
        return resourceRegistry.register(name, resource)
    }

    override fun trackResource(name: String, closer: () -> Unit) {
        resourceRegistry.registerAction(name, closer)
    }

    override fun registerPermission(vararg permissions: String) {
        registerPermissions(*permissions)
    }

    override fun registerMenuButton(
        button: net.lazz.api.module.ModuleMenuButton
    ): AutoCloseable {
        val manager = plugin.services.get<net.lazz.core.services.module.ModuleService>()
        val adapter = net.lazz.core.api.ApiModuleMenuButtonAdapter(this, button)
        manager.registerMenuButton(moduleId, adapter)

        val registration = AutoCloseable {
            manager.unregisterMenuButton(moduleId, adapter)
        }
        val resourceName = "menu-button:${button.javaClass.name}:${button.slot()}"
        return trackResource(resourceName, registration)
    }

    /**
     * A module can be disabled and enabled again without being unloaded. Closing the
     * resource registry is permanent, so enable creates a fresh one.
     */
    internal fun prepareForEnable() {
        if (resourceRegistry.isClosed) {
            resourceRegistry = ModuleResourceRegistry(moduleId)
        }
    }

    fun registerPermissions(vararg permissions: String) {
        permissions.forEach { permission ->
            val normalized = permission.trim()
            if (normalized.isNotEmpty()) {
                registeredPermissions.add(normalized)
            }
        }
    }

    fun getRegisteredPermissions(): List<String> {
        return registeredPermissions.toList()
    }

    fun cleanup() {
        val report = resourceRegistry.closeAll()
        report.failures.forEach { failure ->
            logger.error("Error closing resource '${failure.resource}' in $moduleId: ${failure.error}")
        }

        commandRegistry.unregisterAll()

        namedServices.values.forEach { service ->
            if (service is ModuleLifecycleContract) {
                try {
                    plugin.services.get<net.lazz.core.services.module.ModuleService>()
                        .runModuleCallback(moduleId, "service-onDisable") { service.onDisable() }
                } catch (ex: Exception) {
                    logger.error("Error disabling service in $moduleId: ${ex.message}")
                }
            }
        }

        namedServices.clear()
        registeredPermissions.clear()
    }
}
