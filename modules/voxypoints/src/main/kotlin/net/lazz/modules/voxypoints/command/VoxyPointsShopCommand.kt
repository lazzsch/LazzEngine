package net.lazz.modules.voxypoints.command

import net.lazz.core.services.module.service.command.ModuleCommandRegistry
import net.lazz.core.services.module.service.command.command
import net.lazz.core.services.module.service.command.enum.ModuleArgType
import net.lazz.core.services.module.service.command.`interface`.ModuleCommandExecutable
import net.lazz.modules.voxypoints.VoxyPointsMessages
import net.lazz.modules.voxypoints.service.PointsShopManager
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

class VoxyPointsShopCommand(
    private val shopManager: PointsShopManager,
    private val messages: VoxyPointsMessages
) : ModuleCommandExecutable {

    override fun register(registry: ModuleCommandRegistry) {
        registry.command("vpshop") {
            aliases = listOf("voxypointsshop")

            argument("action", ModuleArgType.STRING) {
                suggestions("open", "setnpc", "reload")
            }

            executesCtx { ctx ->
                handle(ctx.sender, ctx.rawArgs)
            }
        }
    }

    private fun handle(
        sender: CommandSender,
        rawArgs: Array<String>
    ) {
        val action = rawArgs.firstOrNull()?.lowercase()
            ?: return sendUsage(sender)

        when (action) {
            "open" -> openShop(sender)
            "setnpc" -> setNpc(sender)
            "reload" -> reload(sender)
            else -> sendUsage(sender)
        }
    }

    private fun sendUsage(sender: CommandSender) {
        messages.messageList(sender, "shop.usage").forEach(sender::sendMessage)
    }

    private fun openShop(sender: CommandSender) {
        val player = sender as? Player ?: run {
            messages.send(sender, "shop.player_only")
            return
        }

        shopManager.openMainMenu(player)
    }

    private fun setNpc(sender: CommandSender) {
        val player = sender as? Player ?: run {
            messages.send(sender, "shop.player_only")
            return
        }

        if (!sender.hasPermission("voxypoints.admin")) {
            messages.send(sender, "shop.no_permission")
            return
        }

        if (!shopManager.setNpcLocation(player)) {
            messages.send(sender, "shop.npc_invalid")
            return
        }

        messages.send(sender, "shop.setnpc.success")
    }

    private fun reload(sender: CommandSender) {
        if (sender is Player && !sender.hasPermission("voxypoints.admin")) {
            messages.send(sender, "shop.no_permission")
            return
        }

        shopManager.reloadAll()
        messages.send(sender, "shop.reload.success")
    }
}
