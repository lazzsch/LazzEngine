package net.lazz.core.services.language

import net.lazz.core.Core
import net.lazz.core.services.module.data.ModuleActionResult
import net.lazz.core.services.user.UserService
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

class CoreMessageResolver(
    private val plugin: Core
) {

    data class SmartInventoryTexts(
        val closeName: String,
        val pageName: String,
        val prevPageName: String,
        val nextPageName: String,
        val backMenuName: String,
        val prevPageLore: List<String>,
        val nextPageLore: List<String>,
        val closeLore: List<String>,
        val backMenuLore: List<String>
    )

    private val userService by lazy { plugin.services.get<UserService>() }
    private val languageService by lazy { plugin.services.get<LanguageService>() }

    fun get(
        sender: CommandSender?,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String {
        val user = (sender as? Player)?.let { userService.getLoaded(it.uniqueId) }

        return user?.coreGetMsg(key, *placeholders)
            ?: languageService.getMessage("core", languageService.defaultLanguage, key, *placeholders)
    }

    fun getList(
        sender: CommandSender?,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): List<String> {
        val user = (sender as? Player)?.let { userService.getLoaded(it.uniqueId) }

        return user?.coreGetMsgList(key, *placeholders)
            ?: languageService.getMessageList("core", languageService.defaultLanguage, key, *placeholders)
    }

    fun resolve(
        sender: CommandSender?,
        result: ModuleActionResult
    ): String {
        val pairs = result.placeholders.entries
            .map { (key, value) -> key to value }
            .toTypedArray()

        return if (!result.messageKey.isNullOrBlank()) {
            get(sender, result.messageKey, *pairs)
        } else {
            result.message
        }
    }

    fun smartInventory(player: Player): SmartInventoryTexts {
        return SmartInventoryTexts(
            closeName = get(player, "menu.controls.close.name"),
            pageName = get(player, "menu.controls.page.name"),
            prevPageName = get(player, "menu.controls.prev.name"),
            nextPageName = get(player, "menu.controls.next.name"),
            backMenuName = get(player, "menu.controls.back.name"),
            prevPageLore = getList(player, "menu.controls.prev.lore"),
            nextPageLore = getList(player, "menu.controls.next.lore"),
            closeLore = getList(player, "menu.controls.close.lore"),
            backMenuLore = getList(player, "menu.controls.back.lore")
        )
    }
}
