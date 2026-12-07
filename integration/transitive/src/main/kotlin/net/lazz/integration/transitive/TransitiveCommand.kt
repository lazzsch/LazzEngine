package net.lazz.integration.transitive

import net.lazz.core.services.module.service.command.ModuleCommandRegistry
import net.lazz.core.services.module.service.command.command
import net.lazz.core.services.module.service.command.`interface`.ModuleCommandExecutable

class TransitiveCommand : ModuleCommandExecutable {
    override fun register(registry: ModuleCommandRegistry) {
        registry.command("lazzt") {
            executesCtx { ctx ->
                ctx.sender.sendMessage("TRANSITIVE ok")
            }
        }
    }
}
