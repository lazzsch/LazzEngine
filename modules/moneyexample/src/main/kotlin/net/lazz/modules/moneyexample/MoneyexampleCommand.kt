package net.lazz.modules.moneyexample

import net.lazz.core.services.module.service.command.ModuleCommandRegistry
import net.lazz.core.services.module.service.command.command
import net.lazz.core.services.module.service.command.`interface`.ModuleCommandExecutable
import net.lazz.core.services.user.UserService
import org.bukkit.entity.Player

class MoneyexampleCommand(
    private val userService: UserService
) : ModuleCommandExecutable {

    override fun register(registry: ModuleCommandRegistry) {

        registry.command("moneyexample") {
            aliases = listOf("moneyexampletest")

            executes { sender, _ ->

                if (sender !is Player) {
                    sender.sendMessage("This command can only be run by players")
                    return@executes
                }

                val user = userService.getLoaded(sender.uniqueId)
                if (user == null || !user.loaded) {
                    sender.sendMessage("User not loaded!")
                    return@executes
                }

                user.msg("moneyexample", "user_loaded", "loaded" to user.loaded)
            }
        }
    }
}