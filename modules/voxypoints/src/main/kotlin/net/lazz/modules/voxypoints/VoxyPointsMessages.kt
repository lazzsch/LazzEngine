package net.lazz.modules.voxypoints

import net.lazz.core.services.language.LanguageService
import net.lazz.core.services.user.UserService
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

class VoxyPointsMessages(
    private val moduleId: String,
    private val userService: UserService,
    private val languageService: LanguageService
) {

    fun message(
        sender: CommandSender,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String {
        val user = (sender as? Player)?.let { userService.get(it.uniqueId) }
        return if (user != null) {
            user.getMessage(moduleId, key, *placeholders)
        } else {
            fallback(key, *placeholders)
        }
    }

    fun message(
        player: Player,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String {
        val user = userService.get(player.uniqueId)
        return if (user != null) {
            user.getMessage(moduleId, key, *placeholders)
        } else {
            fallback(key, *placeholders)
        }
    }

    fun messageList(
        sender: CommandSender,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): List<String> {
        val user = (sender as? Player)?.let { userService.get(it.uniqueId) }
        return if (user != null) {
            user.getMessageList(moduleId, key, *placeholders)
        } else {
            fallbackList(key, *placeholders)
        }
    }

    fun messageList(
        player: Player,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): List<String> {
        val user = userService.get(player.uniqueId)
        return if (user != null) {
            user.getMessageList(moduleId, key, *placeholders)
        } else {
            fallbackList(key, *placeholders)
        }
    }

    fun send(
        sender: CommandSender,
        key: String,
        vararg placeholders: Pair<String, Any>
    ) {
        sender.sendMessage(message(sender, key, *placeholders))
    }

    fun sendList(
        sender: CommandSender,
        key: String,
        vararg placeholders: Pair<String, Any>
    ) {
        messageList(sender, key, *placeholders).forEach(sender::sendMessage)
    }

    private fun fallback(
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String {
        return languageService.getMessage(
            moduleId,
            languageService.defaultLanguage,
            key,
            *placeholders
        )
    }

    private fun fallbackList(
        key: String,
        vararg placeholders: Pair<String, Any>
    ): List<String> {
        return languageService.getMessageList(
            moduleId,
            languageService.defaultLanguage,
            key,
            *placeholders
        )
    }
}
