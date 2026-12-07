package net.lazz.integration.persist

import net.lazz.core.Core
import net.lazz.core.services.module.AbstractModule
import net.lazz.core.services.module.runtime.ModuleStateSnapshot
import net.lazz.core.services.module.runtime.StatefulModule
import net.lazz.core.services.module.service.command.ModuleCommandRegistry
import net.lazz.core.services.module.service.command.command
import net.lazz.core.services.module.service.command.enum.ModuleArgType
import net.lazz.core.services.module.service.command.`interface`.ModuleCommandExecutable

/**
 * Demonstration of a module-owned database: the connection is opened and closed by this
 * module, never by the Core. The API contract is intentionally not exposed to other
 * modules; this is a persistence validation module.
 */
class PersistModule(
    plugin: Core
) : AbstractModule(plugin = plugin, id = "lazzpersist"), StatefulModule {

    private lateinit var service: PersistService

    override val statePolicy get() = net.lazz.api.module.state.ModuleStatePolicy.BEST_EFFORT

    override fun onEnable() {
        service = PersistService(plugin)
        service.open()
        context.trackResource("persistence-connection") { service.close() }
        registerCommands(PersistCommand(service))
        context.logger.info("Persistence module opened own database")
    }

    override fun onDisable() {
        service.close()
    }

    override fun exportState(): ModuleStateSnapshot {
        return ModuleStateSnapshot(1, mapOf("count" to service.count(), "sum" to service.sum()))
    }

    override fun restoreState(snapshot: ModuleStateSnapshot) {
        // Never replay transactions on restore. The database is the source of truth;
        // verify only, so a reload cannot duplicate rewards or sessions.
        val count = service.count()
        val sum = service.sum()
        context.logger.info("Persistence restore verified count=$count sum=$sum snapshot=${snapshot.data}")
    }
}

class PersistCommand(
    private val service: PersistService
) : ModuleCommandExecutable {

    override fun register(registry: ModuleCommandRegistry) {
        registry.command("lazzpersist") {
            permission = "lazzpersist.use"
            argument("action", ModuleArgType.STRING) {
                suggestions("add", "fail", "count", "sum", "verify")
            }
            argument("id", ModuleArgType.STRING)
            argument("amount", ModuleArgType.INTEGER)

            executesCtx { ctx ->
                val sender = ctx.sender
                when (ctx.getString("action")?.lowercase()) {
                    "add" -> {
                        val id = ctx.getString("id") ?: return@executesCtx
                        val amount = ctx.getInt("amount") ?: 0
                        service.record(id, amount)
                        sender.sendMessage("PERSIST add id=$id amount=$amount count=${service.count()} sum=${service.sum()}")
                    }
                    "fail" -> {
                        val id = ctx.getString("id") ?: "fail"
                        val amount = ctx.getInt("amount") ?: 0
                        service.failingTransaction(id, amount)
                        sender.sendMessage("PERSIST fail unexpectedly committed")
                    }
                    "count" -> sender.sendMessage("PERSIST count=${service.count()}")
                    "sum" -> sender.sendMessage("PERSIST sum=${service.sum()}")
                    else -> sender.sendMessage(
                        "PERSIST verify count=${service.count()} sum=${service.sum()} open=${service.isOpen()}"
                    )
                }
            }
        }
    }
}
