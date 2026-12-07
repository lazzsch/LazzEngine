package net.lazz.core.services.module

import net.lazz.core.Core
import net.lazz.core.services.module.model.ModuleModel
import net.lazz.core.services.module.service.command.`interface`.ModuleCommandExecutable
import org.bukkit.Bukkit
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.scheduler.BukkitTask
import java.util.concurrent.ExecutorService

abstract class AbstractModule(
    final override val id: String,
    plugin: Core
) : ModuleModel {

    val context = ModuleContext(plugin, id)

    protected val plugin: Core
        get() = context.plugin

    // ================= COMMANDS =================

    fun registerCommands(vararg commands: ModuleCommandExecutable) {
        commands.forEach { it.register(context.commandRegistry) }
    }

    fun registerPermissions(vararg permissions: String) {
        context.registerPermissions(*permissions)
    }

    // ================= LISTENERS =================

    private val registeredListeners = mutableListOf<Listener>()

    fun registerListeners(vararg listeners: Listener) {
        val pm = Bukkit.getPluginManager()

        listeners.forEach { listener ->
            if (registeredListeners.contains(listener)) return@forEach

            pm.registerEvents(listener, plugin)
            registeredListeners.add(listener)

            // The engine also owns the listener through the resource registry, so a
            // disable/unload path that forgets unregisterListeners still releases it.
            context.trackResource("listener:${listener.javaClass.name}") {
                HandlerList.unregisterAll(listener)
            }
        }
    }

    fun unregisterListeners() {
        registeredListeners.forEach {
            try {
                HandlerList.unregisterAll(it)
            } catch (_: Exception) {
            }
        }
        registeredListeners.clear()
    }

    // ================= ENGINE-OWNED RESOURCES =================

    fun trackTask(task: BukkitTask) {
        context.trackResource("task:${task.taskId}") { task.cancel() }
    }

    fun trackExecutor(executor: ExecutorService) {
        context.trackResource("executor:${executor.javaClass.name}") { executor.shutdownNow() }
    }

    fun <T : AutoCloseable> trackResource(name: String, resource: T): T {
        return context.trackResource(name, resource)
    }

    fun trackResource(name: String, closer: () -> Unit) {
        context.trackResource(name, closer)
    }

    internal fun disableRuntime() {
        unregisterListeners()
    }

    internal fun unloadRuntime() {
        context.commandRegistry.unregisterAll()
        unregisterListeners()
    }

    // ================= LIFECYCLE =================

    override fun onEnable() {}

    override fun onDisable() {}
}
