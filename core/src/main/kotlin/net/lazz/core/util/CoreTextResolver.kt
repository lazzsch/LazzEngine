package net.lazz.core.util

import net.lazz.core.Core
import net.lazz.core.services.language.LanguageService
import net.lazz.core.services.module.data.ModuleActionResult
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.core.services.user.UserService
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.UUID

class CoreTextResolver(
    private val plugin: Core
) {

    private val userService by lazy { plugin.services.get<UserService>() }
    private val languageService by lazy { plugin.services.get<LanguageService>() }

    fun text(
        sender: CommandSender?,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String {
        return when (sender) {
            is Player -> text(sender, key, *placeholders)
            else -> fallbackText(key, *placeholders)
        }
    }

    fun text(
        player: Player,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String {
        return text(player.uniqueId, key, *placeholders)
    }

    fun text(
        uuid: UUID,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String {
        val user = userService.getLoaded(uuid)
        return user?.coreGetMsg(key, *placeholders) ?: fallbackText(key, *placeholders)
    }

    fun lines(
        player: Player,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): List<String> {
        val user = userService.getLoaded(player.uniqueId)
        return user?.coreGetMsgList(key, *placeholders) ?: fallbackLines(key, *placeholders)
    }

    fun send(
        sender: CommandSender,
        key: String,
        vararg placeholders: Pair<String, Any>
    ) {
        sender.sendMessage(text(sender, key, *placeholders))
    }

    fun resolve(
        sender: CommandSender?,
        result: ModuleActionResult
    ): String {
        val key = result.messageKey ?: return result.message
        val placeholders = result.placeholders
            .map { (placeholder, value) -> placeholder to value }
            .toTypedArray()

        return text(sender, key, *placeholders)
    }

    fun inventory(
        holderName: String,
        title: String,
        player: Player,
        isPaginated: Boolean = false,
        rows: Int = 6,
        backMenuAction: (() -> Unit)? = null,
        items: List<ItemStack> = emptyList()
    ): SmartInventory {
        return SmartInventory(
            holderName = holderName,
            title = title,
            items = items,
            player = player,
            isPaginated = isPaginated,
            closeName = text(player, "menu.controls.close.name"),
            pageName = text(player, "menu.controls.page.name"),
            prevPageName = text(player, "menu.controls.prev.name"),
            nextPageName = text(player, "menu.controls.next.name"),
            backMenuName = text(player, "menu.controls.back.name"),
            prevPageLore = lines(player, "menu.controls.prev.lore"),
            nextPageLore = lines(player, "menu.controls.next.lore"),
            closeLore = lines(player, "menu.controls.close.lore"),
            backMenuLore = lines(player, "menu.controls.back.lore"),
            backMenuAction = backMenuAction,
            rows = rows
        )
    }

    private fun fallbackText(
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String {
        return languageService.getMessage("core", languageService.defaultLanguage, key, *placeholders)
    }

    private fun fallbackLines(
        key: String,
        vararg placeholders: Pair<String, Any>
    ): List<String> {
        return languageService.getMessageList("core", languageService.defaultLanguage, key, *placeholders)
    }
}
