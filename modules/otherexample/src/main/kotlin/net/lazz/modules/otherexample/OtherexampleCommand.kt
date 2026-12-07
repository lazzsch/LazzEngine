package net.lazz.modules.otherexample

import net.lazz.core.services.module.api.ModuleAPI
import net.lazz.core.services.module.service.command.ModuleCommandRegistry
import net.lazz.core.services.module.service.command.command
import net.lazz.core.services.module.service.command.`interface`.ModuleCommandExecutable
import net.lazz.core.services.module.service.command.enum.CommandMessageMode
import net.lazz.core.services.module.service.command.enum.ModuleArgType
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.util.UUID

class OtherexampleCommand : ModuleCommandExecutable {

    companion object {
        private const val API = "moneyexampleservice"
    }

    override fun register(registry: ModuleCommandRegistry) {

        registry.command("money") {

            aliases = listOf("cash", "bal")

            permission = "cash.money"
            subCommandPermissions(
                "add" to "cash.money.add",
                "remove" to "cash.money.remove",
                "set" to "cash.money.set"
            )

            hideWithoutPermission = false
            hideSubCommandsWithoutPermission = true
            messageMode = CommandMessageMode.ACTIONBAR
            permissionMessageUser = "command.no_permission"
            cooldown = 3000
            cooldownBypassPermission = "cash.money.bypasscooldown"
            cooldownMessageUser = "command.cooldown"

            argument("action", ModuleArgType.STRING) {
                suggestions("view", "add", "remove", "set")
            }

            argument("target", ModuleArgType.PLAYER)

            argument("amount", ModuleArgType.INTEGER) {
                subCommands("add", "remove", "set")
                suggestions("100", "500", "1000")
            }

            // ================= EXECUÇÃO =================
            executesCtx { ctx ->

                val sender = ctx.sender

                if (!ModuleAPI.has(API)) {
                    sender.sendMessage("§cMoney API not available.")
                    return@executesCtx
                }

                val action = ctx.getString("action")

                // /money
                if (action == null) {
                    if (sender !is Player) {
                        sender.sendMessage("§cUse: /money <player>")
                        return@executesCtx
                    }

                    val balance = get(sender.uniqueId)
                    sender.sendMessage("§eYour balance: §f$balance")
                    return@executesCtx
                }

                when (action.lowercase()) {

                    "view" -> {
                        val target = ctx.getPlayer("target") ?: run {
                            sender.sendMessage("§cPlayer not specified.")
                            return@executesCtx
                        }

                        val balance = get(target.uniqueId)
                        sender.sendMessage("§eBalance of §f${target.name}§e: §a$balance")
                    }

                    "add", "remove", "set" -> {
                        val target = ctx.getPlayer("target") ?: run {
                            sender.sendMessage("§cPlayer not specified.")
                            return@executesCtx
                        }

                        var amount = ctx.getInt("amount") ?: run {
                            sender.sendMessage("§cAmount not specified or invalid.")
                            return@executesCtx
                        }

                        if (action == "remove") amount = -amount

                        if (action == "set") set(target.uniqueId, amount)
                        else add(target.uniqueId, amount)

                        val msg = when (action) {
                            "add" -> "§aAdded"
                            "remove" -> "§cRemoved"
                            else -> "§eSet"
                        }

                        sender.sendMessage("$msg §f${Math.abs(amount)}§7 to/of §f${target.name}")
                    }

                    else -> sendHelp(sender)
                }
            }
        }
    }

    // ================= API =================
    private fun get(uuid: UUID) =
        ModuleAPI.callAs<Int>(API, "get", uuid) ?: 0

    private fun add(uuid: UUID, value: Int) =
        ModuleAPI.call(API, "add", uuid, value)

    private fun set(uuid: UUID, value: Int) =
        ModuleAPI.call(API, "set", uuid, value)

    // ================= HELP =================
    private fun sendHelp(sender: CommandSender) {
        sender.sendMessage("§cUsage:")
        sender.sendMessage("§7/money view <player>")
        sender.sendMessage("§7/money add <player> <amount>")
        sender.sendMessage("§7/money remove <player> <amount>")
        sender.sendMessage("§7/money set <player> <amount>")
    }
}
