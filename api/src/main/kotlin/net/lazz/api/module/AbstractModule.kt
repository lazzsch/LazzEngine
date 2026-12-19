package net.lazz.api.module

import net.lazz.api.command.ModuleCommand
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.scheduler.BukkitTask
import java.util.concurrent.ExecutorService

/**
 * Module base class for the public API. It contains no engine implementation: all
 * commands/listeners/resources are owned by the Core-provided [ModuleContext].
 */
abstract class AbstractModule(
    final override val id: String,
    protected val context: ModuleContext
) : Module {

    protected val engine get() = context.engine

    protected val plugin get() = context.engine.plugin

    fun registerCommands(vararg commands: ModuleCommand) {
        commands.forEach { it.register(context.commands) }
    }

    fun registerPermissions(vararg permissions: String) {
        context.registerPermission(*permissions)
    }

    fun registerMenuButton(button: ModuleMenuButton): AutoCloseable {
        return context.registerMenuButton(button)
    }

    fun registerListeners(vararg listeners: Listener) {
        val manager = plugin.server.pluginManager

        listeners.forEach { listener ->
            manager.registerEvents(listener, plugin)
            context.trackResource("listener:${listener.javaClass.name}") {
                HandlerList.unregisterAll(listener)
            }
        }
    }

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
}
