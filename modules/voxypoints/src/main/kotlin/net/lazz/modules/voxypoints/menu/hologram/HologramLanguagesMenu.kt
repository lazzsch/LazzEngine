package net.lazz.modules.voxypoints.menu.hologram

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.voxypoints.VoxyPointsMessages
import net.lazz.modules.voxypoints.menu.VoxyPointsMenuStyle
import net.lazz.modules.voxypoints.service.VoxyPointsApi
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.Locale

class HologramLanguagesMenu(
    private val messages: VoxyPointsMessages,
    private val api: VoxyPointsApi
) {

    companion object {
        private const val SLOT_STATUS = 4
    }

    fun open(player: Player, moduleId: String, manager: ModuleService) {
        val controls = CoreMessageResolver(manager.plugin).smartInventory(player)
        val languages = api.getNpcHologramLanguages()
        val selectedLanguage = normalizeLanguageCode(api.getPlayerLanguage(player))
        val slots = languageSlots()

        val menu = SmartInventory(
            holderName = "voxypoints_hologram_languages",
            title = messages.message(player, "config_menu.hologram_languages_menu.title"),
            items = emptyList(),
            player = player,
            rows = 6,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "module:$moduleId"),
            backMenuAction = { HologramConfigMenu(messages, api).open(player, moduleId, manager) },
            closeName = controls.closeName,
            pageName = controls.pageName,
            prevPageName = controls.prevPageName,
            nextPageName = controls.nextPageName,
            backMenuName = controls.backMenuName,
            prevPageLore = controls.prevPageLore,
            nextPageLore = controls.nextPageLore,
            closeLore = controls.closeLore,
            backMenuLore = controls.backMenuLore
        )

        VoxyPointsMenuStyle.applyBackdrop(menu, reservedSlots = HologramMenuSlots.footerSlots())
        menu.setCustomItem(SLOT_STATUS, { buildStatusItem(player, languages.size, selectedLanguage) })

        languages.forEachIndexed { index, language ->
            val slot = slots.getOrNull(index) ?: return@forEachIndexed
            menu.setCustomItem(slot, { buildLanguageItem(player, language, selectedLanguage) }) {
                player.closeInventory()
                Bukkit.getScheduler().runTask(api.plugin, Runnable {
                    HologramLinesMenu(messages, api).open(player, moduleId, manager, language)
                })
            }
        }
        menu.open()
    }

    private fun buildStatusItem(player: Player, totalLanguages: Int, selectedLanguage: String): ItemStack {
        return item(
            material = Material.PAPER,
            name = messages.message(player, "config_menu.hologram_languages_menu.status.name"),
            lore = messages.messageList(
                player,
                "config_menu.hologram_languages_menu.status.lore",
                "languages" to totalLanguages,
                "language" to formatLanguage(selectedLanguage)
            )
        )
    }

    private fun buildLanguageItem(player: Player, language: String, selectedLanguage: String): ItemStack {
        val normalized = normalizeLanguageCode(language)
        val selected = normalized == selectedLanguage
        val lineCount = api.getNpcHologramLineCount(language)
        val maxLineCount = api.getNpcHologramMaxLineCount()

        return item(
            material = if (selected) Material.ENCHANTED_BOOK else Material.BOOK,
            name = messages.message(
                player,
                "config_menu.hologram_languages_menu.language.name",
                "language" to formatLanguage(language)
            ),
            lore = messages.messageList(
                player,
                "config_menu.hologram_languages_menu.language.lore",
                "language" to formatLanguage(language),
                "lines" to lineCount,
                "max" to maxLineCount,
                "selected" to selectionState(player, selected)
            )
        )
    }

    private fun languageSlots(): List<Int> {
        return HologramMenuSlots.languageSlots()
    }

    private fun normalizeLanguageCode(language: String): String {
        return language.trim().lowercase(Locale.ROOT)
    }

    private fun formatLanguage(language: String): String {
        return language.trim().lowercase(Locale.ROOT).replace('_', '-').uppercase(Locale.ROOT)
    }

    private fun state(player: Player, enabled: Boolean): String {
        return messages.message(
            player,
            if (enabled) "config_menu.state.enabled" else "config_menu.state.disabled"
        )
    }

    private fun selectionState(player: Player, selected: Boolean): String {
        return messages.message(
            player,
            if (selected) "config_menu.hologram_languages_menu.selected" else "config_menu.hologram_languages_menu.unselected"
        )
    }

    private fun item(
        material: Material,
        name: String,
        lore: List<String>
    ): ItemStack {
        return ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(name)
            meta.lore = lore
            itemMeta = meta
        }
    }
}
