package net.lazz.examples.pvp.command

import net.lazz.core.services.module.service.command.ModuleCommandRegistry
import net.lazz.core.services.module.service.command.command
import net.lazz.core.services.module.service.command.enum.ModuleArgType
import net.lazz.core.services.module.service.command.`interface`.ModuleCommandExecutable
import net.lazz.examples.pvp.api.PvpApi

class PvpCommand(
    private val api: PvpApi
) : ModuleCommandExecutable {

    override fun register(registry: ModuleCommandRegistry) {
        registry.command("lazzpvp") {
            permission = "lazzpvp.use"
            argument("action", ModuleArgType.STRING) { suggestions("status", "tag") }
            argument("target", ModuleArgType.PLAYER)

            executesCtx { ctx ->
                val sender = ctx.sender
                val player = ctx.getPlayer("target") ?: return@executesCtx

                when (ctx.getString("action")?.lowercase()) {
                    "tag" -> {
                        api.markCombat(player.uniqueId, 15_000)
                        sender.sendMessage("${player.name} is now in combat.")
                    }
                    else -> sender.sendMessage(
                        "${player.name}: inCombat=${api.isInCombat(player.uniqueId)} " +
                            "remaining=${api.combatRemainingMillis(player.uniqueId)}ms"
                    )
                }
            }
        }
    }
}
