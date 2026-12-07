package net.lazz.modules.voxypoints.command

import net.lazz.core.services.module.service.command.ModuleCommandRegistry
import net.lazz.core.services.module.service.command.command
import net.lazz.core.services.module.service.command.enum.ModuleArgType
import net.lazz.core.services.module.service.command.`interface`.ModuleCommandExecutable
import net.lazz.core.services.user.User
import net.lazz.core.services.user.UserService
import net.lazz.modules.voxypoints.VoxyPointsMessages
import net.lazz.modules.voxypoints.service.PointsManager
import net.lazz.modules.voxypoints.service.PointsShopManager
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.util.UUID

class VoxyPointsCommand(
    private val userService: UserService,
    private val pointsManager: PointsManager,
    private val shopManager: PointsShopManager,
    private val messages: VoxyPointsMessages
) : ModuleCommandExecutable {

    override fun register(registry: ModuleCommandRegistry) {
        registry.command("vp") {
            aliases = listOf("points")

            argument("action", ModuleArgType.STRING) {
                suggestions("buy", "view", "history", "give", "remove", "shop", "balance")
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
            "help" -> sendUsage(sender)
            "shop" -> openShop(sender)
            "buy" -> handleBuy(sender, rawArgs)
            "view", "balance" -> handleView(sender, rawArgs)
            "history" -> handleHistory(sender, rawArgs)
            "give" -> handleGive(sender, rawArgs)
            "remove" -> handleRemove(sender, rawArgs)
            else -> sendUsage(sender)
        }
    }

    private fun sendUsage(sender: CommandSender) {
        messages.messageList(sender, "command.usage").forEach(sender::sendMessage)
    }

    private fun openShop(sender: CommandSender) {
        val player = sender as? Player ?: run {
            messages.send(sender, "command.player_only")
            return
        }

        shopManager.openMainMenu(player)
    }

    private fun handleView(
        sender: CommandSender,
        rawArgs: Array<String>
    ) {
        val target = if (rawArgs.size > 1) {
            resolveUser(rawArgs[1])
        } else if (sender is Player) {
            userService.get(sender.uniqueId)
        } else {
            null
        }

        if (target == null) {
            if (sender is Player && rawArgs.size <= 1) {
                messages.send(sender, "command.player_not_loaded")
            } else {
                sendUsage(sender)
            }
            return
        }

        val balance = pointsManager.getBalance(target)
        val targetName = target.getName()
        val formatted = pointsManager.formatPoints(balance, true)

        if (sender is Player) {
            messages.send(
                sender,
                "command.view",
                "player" to targetName,
                "balance" to formatted
            )
            return
        }

        sender.sendMessage(
            messages.message(
                sender,
                "command.view",
                "player" to targetName,
                "balance" to formatted
            )
        )
    }

    private fun handleHistory(
        sender: CommandSender,
        rawArgs: Array<String>
    ) {
        val target = if (rawArgs.size > 1) {
            resolveUser(rawArgs[1])
        } else if (sender is Player) {
            userService.get(sender.uniqueId)
        } else {
            null
        }

        if (target == null) {
            sendUsage(sender)
            return
        }

        val history = pointsManager.getHistory(target)
        if (history.isEmpty()) {
            messages.send(sender, "command.history.empty")
            return
        }

        val targetName = target.getName()
        messages.message(
            sender,
            "command.history.header",
            "player" to targetName
        ).let(sender::sendMessage)

        history.forEachIndexed { index, entry ->
            sender.sendMessage(
                messages.message(
                    sender,
                    "command.history.entry",
                    "index" to (index + 1),
                    "entry" to entry.toString()
                )
            )
        }
    }

    private fun handleBuy(
        sender: CommandSender,
        rawArgs: Array<String>
    ) {
        val player = sender as? Player ?: run {
            messages.send(sender, "command.player_only")
            return
        }

        val user = userService.get(player.uniqueId) ?: run {
            messages.send(player, "command.player_not_loaded")
            return
        }

        if (rawArgs.size < 2) {
            sendUsage(sender)
            return
        }

        val amount = rawArgs[1].toIntOrNull() ?: run {
            messages.send(sender, "command.invalid_amount")
            return
        }

        val reason = rawArgs.drop(2).joinToString(" ").ifBlank { "Compra" }
        val newBalance = pointsManager.purchase(user, amount, reason) ?: run {
            messages.send(sender, "command.insufficient")
            return
        }

        messages.send(
            sender,
            "command.buy.success",
            "amount" to amount,
            "reason" to reason,
            "balance" to pointsManager.formatPoints(newBalance, true)
        )
    }

    private fun handleGive(
        sender: CommandSender,
        rawArgs: Array<String>
    ) {
        if (sender is Player && !sender.hasPermission("voxypoints.admin")) {
            messages.send(sender, "command.no_permission")
            return
        }

        if (rawArgs.size < 3) {
            sendUsage(sender)
            return
        }

        val target = resolveUser(rawArgs[1]) ?: run {
            messages.send(sender, "command.player_not_loaded")
            return
        }

        val amount = rawArgs[2].toIntOrNull() ?: run {
            messages.send(sender, "command.invalid_amount")
            return
        }

        val reason = rawArgs.drop(3).joinToString(" ").ifBlank { "Admin" }
        val newBalance = pointsManager.addPoints(target, amount, reason) ?: run {
            messages.send(sender, "command.invalid_amount")
            return
        }

        messages.send(
            sender,
            "command.give.success",
            "player" to target.getName(),
            "amount" to amount,
            "balance" to pointsManager.formatPoints(newBalance, true)
        )
    }

    private fun handleRemove(
        sender: CommandSender,
        rawArgs: Array<String>
    ) {
        if (sender is Player && !sender.hasPermission("voxypoints.admin")) {
            messages.send(sender, "command.no_permission")
            return
        }

        if (rawArgs.size < 3) {
            sendUsage(sender)
            return
        }

        val target = resolveUser(rawArgs[1]) ?: run {
            messages.send(sender, "command.player_not_loaded")
            return
        }

        val amount = rawArgs[2].toIntOrNull() ?: run {
            messages.send(sender, "command.invalid_amount")
            return
        }

        val reason = rawArgs.drop(3).joinToString(" ").ifBlank { "Admin" }
        val newBalance = pointsManager.removePoints(target, amount, reason) ?: run {
            messages.send(sender, "command.insufficient")
            return
        }

        messages.send(
            sender,
            "command.remove.success",
            "player" to target.getName(),
            "amount" to amount,
            "balance" to pointsManager.formatPoints(newBalance, true)
        )
    }

    private fun resolveUser(token: String): User? {
        val uuid = token.toUuidOrNull()

        if (uuid != null) {
            return userService.get(uuid)
        }

        Bukkit.getPlayerExact(token)?.let { online ->
            return userService.get(online.uniqueId)
        }

        val offline = Bukkit.getOfflinePlayer(token)
        if (!offline.hasPlayedBefore() && !offline.isOnline) {
            return null
        }

        return userService.get(offline.uniqueId)
    }

    private fun String.toUuidOrNull(): UUID? {
        return runCatching { UUID.fromString(this) }.getOrNull()
    }
}
