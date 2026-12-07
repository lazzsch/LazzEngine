package net.lazz.integration.optional

import net.lazz.core.services.module.api.ModuleAPI
import net.lazz.core.services.module.service.command.ModuleCommandRegistry
import net.lazz.core.services.module.service.command.command
import net.lazz.core.services.module.service.command.`interface`.ModuleCommandExecutable

class OptionalCommand : ModuleCommandExecutable {
    override fun register(registry: ModuleCommandRegistry) {
        registry.command("lazzoptional") {
            executesCtx { ctx ->
                ctx.sender.sendMessage(
                    "OPTIONAL pvpPresent=${ModuleAPI.has("lazzpvp")} " +
                        "services=${ModuleAPI.services().availableContracts().size}"
                )
            }
        }
    }
}
