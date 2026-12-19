package net.lazz.api.module

import net.lazz.api.LazzEngine
import net.lazz.api.command.CommandRegistry
import net.lazz.api.service.ModuleApiKey
import kotlin.reflect.KClass
import java.util.concurrent.CompletionStage
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import net.lazz.api.service.SmartInventoryApi
import net.lazz.api.service.UserDataProviderApi

data class ServiceLeaseInfo(
    val contract: String,
    val owner: String,
    val version: String,
    val generation: Long,
    val state: String,
    val activeLeases: Int
)

interface ModuleLogger {
    fun debug(message: String)
    fun info(message: String)
    fun warn(message: String)
    fun error(message: String)

    /** Logs an error and lets the engine associate the throwable with this module. */
    fun error(message: String, throwable: Throwable) {
        error(if (throwable.message.isNullOrBlank()) message else "$message: ${throwable.message}")
    }
}

/**
 * Public per-module context. The Core implementation owns the resources, commands and
 * typed service registry behind these methods.
 */
interface ModuleContext {

    val engine: LazzEngine

    val moduleId: String

    val logger: ModuleLogger

    /**
     * Module-scoped diagnostics. Reports made through this instance are automatically
     * attributed to the owning module and health checks are removed on unload.
     */
    val diagnostics: net.lazz.api.diagnostics.DiagnosticsApi
        get() = engine.requireService(net.lazz.api.diagnostics.DiagnosticsApi::class)

    val commands: CommandRegistry

    /**
     * Returns an unleased direct reference. Do not retain it across provider reload;
     * use [withService] for calls that must remain valid during hot reload.
     */
    fun <T : Any> requireService(type: KClass<T>): T

    /** Returns an unleased direct reference; see [requireService] for reload caveats. */
    fun <T : Any> getServiceOrNull(type: KClass<T>): T?

    /**
     * Runs [operation] under a generation lease for external module services. Native
     * Core services use Core lifetime and are resolved through the public engine API.
     */
    fun <T : Any, R> withService(type: Class<T>, operation: (T) -> R): R

    /**
     * Holds the provider lease until the returned stage itself completes. Cancelling a
     * dependent stage does not release the lease while the provider's work is running.
     */
    fun <T : Any, R> withServiceAsync(
        type: Class<T>,
        operation: (T) -> CompletionStage<R>
    ): CompletionStage<R>

    /** Active lease counts and generations for administrator diagnostics. */
    fun serviceLeases(): List<ServiceLeaseInfo>

    /** Creates and automatically tracks a Core-owned inventory resource for this module. */
    fun createSmartInventory(
        holderName: String,
        title: String,
        player: Player,
        items: List<ItemStack> = emptyList(),
        paginated: Boolean = false,
        rows: Int = 6,
        syncChannels: Set<String> = emptySet()
    ): SmartInventoryApi

    /** Registers a provider owned by this module generation; unload waits for its removal and saves loaded data. */
    fun <T : Any> registerUserDataProvider(
        id: String,
        dataType: Class<T>,
        provider: UserDataProviderApi<T>
    ): AutoCloseable

    /**
     * Registers a custom button in this module's detail menu (`/lm` -> module).
     * The button is tracked as a module resource and removed on disable/unload.
     * Calling [AutoCloseable.close] removes only this registration.
     */
    fun registerMenuButton(button: ModuleMenuButton): AutoCloseable {
        throw UnsupportedOperationException("Module menu buttons require a Core that implements LazzEngine API 2.0.0-rc.5 or newer")
    }

    /** Returns an unleased direct reference that must not be cached across provider reload. */
    fun <T : Any> requireService(key: ModuleApiKey<T>): T

    fun <T : AutoCloseable> trackResource(name: String, resource: T): T

    fun trackResource(name: String, closer: () -> Unit)

    fun registerPermission(vararg permissions: String)
}
