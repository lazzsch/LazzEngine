package net.lazz.core.services.restart.command

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.restart.RestartService
import net.lazz.core.services.restart.menu.RestartMenu
import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

class RestartCommand(
    private val restartService: RestartService
) : CommandExecutor {

    private val messages = CoreMessageResolver(restartService.plugin)

    companion object {
        const val PERMISSION = "lazzengine.restart"
    }

    override fun onCommand(
        sender: CommandSender,
        command: Command,
        label: String,
        args: Array<out String>
    ): Boolean {
        if (!sender.hasPermission(PERMISSION)) {
            sender.sendMessage(
                messages.get(
                    sender,
                    "command.no_permission",
                    "permission" to PERMISSION,
                    "command" to label
                )
            )
            return true
        }

        when (args.firstOrNull()?.lowercase()) {
            null, "menu" -> {
                if (sender !is Player) {
                    sender.sendMessage(messages.get(sender, "restart.command.player_only"))
                    return true
                }

                RestartMenu(restartService).open(sender)
            }

            "start", "now" -> {
                if (!restartService.forceRestart()) {
                    sender.sendMessage(messages.get(sender, "restart.command.already_running"))
                    return true
                }

                sender.sendMessage(messages.get(sender, "restart.command.started"))
            }

            "reload" -> {
                if (!restartService.reload()) {
                    sender.sendMessage(messages.get(sender, "restart.command.already_running"))
                    return true
                }

                sender.sendMessage(messages.get(sender, "restart.command.reloaded"))
            }

            else -> {
                sender.sendMessage(messages.get(sender, "restart.command.usage"))
            }
        }

        return true
    }
}
