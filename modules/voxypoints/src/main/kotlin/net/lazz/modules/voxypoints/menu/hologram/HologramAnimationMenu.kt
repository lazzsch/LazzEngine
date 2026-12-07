package net.lazz.modules.voxypoints.menu.hologram

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.voxypoints.VoxyPointsMessages
import net.lazz.modules.voxypoints.hologram.HologramAnimationSupport
import net.lazz.modules.voxypoints.menu.VoxyPointsMenuStyle
import net.lazz.modules.voxypoints.model.VoxyPointsHologramLine
import net.lazz.modules.voxypoints.model.VoxyPointsHologramLineType
import net.lazz.modules.voxypoints.service.VoxyPointsApi
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.Locale

class HologramAnimationMenu(
    private val messages: VoxyPointsMessages,
    private val api: VoxyPointsApi
) {

    companion object {
        private const val SLOT_STATUS = 4
        private const val SLOT_CURRENT = 47
    }

    fun open(player: Player, moduleId: String, manager: ModuleService, language: String, index: Int) {
        val controls = CoreMessageResolver(manager.plugin).smartInventory(player)
        val line = api.getNpcHologramLine(language, index) ?: return openLineMissing(player, moduleId, manager, language)
        val animations = HologramAnimationSupport.availableAnimationNames()

        val menu = SmartInventory(
            holderName = "voxypoints_hologram_animation_$index",
            title = messages.message(
                player,
                "config_menu.hologram_animation_menu.title",
                "type" to lineTypeLabel(player, line.type),
                "language" to formatLanguage(language)
            ),
            items = emptyList(),
            player = player,
            rows = 6,
            isPaginated = false,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "module:$moduleId"),
            backMenuAction = { HologramLineEditorMenu(messages, api).open(player, moduleId, manager, language, index) },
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
        menu.setCustomItem(SLOT_STATUS, { buildStatusItem(player, language, line, animations.size) })
        menu.setCustomItem(SLOT_CURRENT, { buildCurrentItem(player, line) })
        registerAnimationOptions(menu, player, moduleId, manager, language, index, line, animations)
        menu.open()
    }

    private fun registerAnimationOptions(
        menu: SmartInventory,
        player: Player,
        moduleId: String,
        manager: ModuleService,
        language: String,
        index: Int,
        line: VoxyPointsHologramLine,
        animations: List<String>
    ) {
        val current = line.animation
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(HologramAnimationSupport::normalizeAnimationKey)

        val options = buildList {
            add(null to buildNoneItem(player, current == null))
            animations.forEach { animation ->
                val normalized = HologramAnimationSupport.normalizeAnimationKey(animation)
                add(normalized to buildAnimationOptionItem(player, animation, current == normalized))
            }
        }

        val slots = HologramMenuSlots.animationSlots()

        options.zip(slots).forEach { (entry, slot) ->
            val value = entry.first
            val item = entry.second

            menu.setCustomItem(slot, { item }) {
                val updated = api.getNpcHologramLine(language, index)?.copy(
                    animation = value
                ) ?: run {
                    openLineMissing(player, moduleId, manager, language)
                    return@setCustomItem
                }

                if (!api.updateNpcHologramLine(language, index, updated)) {
                    openLineMissing(player, moduleId, manager, language)
                    return@setCustomItem
                }

                player.closeInventory()
                player.sendMessage(messages.message(player, "config_menu.messages.hologram_line_updated"))
                Bukkit.getScheduler().runTask(api.plugin, Runnable {
                    HologramLineEditorMenu(messages, api).open(player, moduleId, manager, language, index)
                })
            }
        }

    }

    private fun buildStatusItem(
        player: Player,
        language: String,
        line: VoxyPointsHologramLine,
        animationCount: Int
    ): ItemStack {
        val current = line.animation
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(HologramAnimationSupport::formatAnimationName)
            ?: messages.message(player, "config_menu.hologram_line_menu.animation.none")

        return item(
            material = Material.PAPER,
            name = messages.message(player, "config_menu.hologram_animation_menu.status.name"),
            lore = messages.messageList(
                player,
                "config_menu.hologram_animation_menu.status.lore",
                "type" to lineTypeLabel(player, line.type),
                "current" to current,
                "count" to animationCount,
                "language" to formatLanguage(language)
            )
        )
    }

    private fun buildCurrentItem(
        player: Player,
        line: VoxyPointsHologramLine
    ): ItemStack {
        val hasAnimation = line.animation
            ?.trim()
            ?.takeIf { it.isNotEmpty() } != null
        val current = if (hasAnimation) {
            line.animation
                ?.trim()
                ?.let(HologramAnimationSupport::formatAnimationName)
                ?: messages.message(player, "config_menu.hologram_line_menu.animation.none")
        } else {
            messages.message(player, "config_menu.hologram_line_menu.animation.none")
        }

        return item(
            material = if (hasAnimation) Material.ENCHANTED_BOOK else Material.BOOK,
            name = messages.message(player, "config_menu.hologram_animation_menu.current.name"),
            lore = messages.messageList(
                player,
                "config_menu.hologram_animation_menu.current.lore",
                "type" to lineTypeLabel(player, line.type),
                "current" to current
            )
        )
    }

    private fun buildNoneItem(player: Player, selected: Boolean): ItemStack {
        return item(
            material = if (selected) Material.LIME_WOOL else Material.RED_WOOL,
            name = messages.message(player, "config_menu.hologram_animation_menu.none.name"),
            lore = messages.messageList(player, "config_menu.hologram_animation_menu.none.lore")
        )
    }

    private fun buildAnimationOptionItem(
        player: Player,
        animation: String,
        selected: Boolean
    ): ItemStack {
        return item(
            material = if (selected) Material.NETHER_STAR else Material.FIREWORK_ROCKET,
            name = messages.message(
                player,
                "config_menu.hologram_animation_menu.option.name",
                "animation" to HologramAnimationSupport.formatAnimationName(animation)
            ),
            lore = messages.messageList(
                player,
                "config_menu.hologram_animation_menu.option.lore",
                "animation" to HologramAnimationSupport.formatAnimationName(animation)
            )
        )
    }

    private fun openLineMissing(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        language: String
    ) {
        player.sendMessage(messages.message(player, "config_menu.messages.hologram_line_missing"))
        Bukkit.getScheduler().runTask(api.plugin, Runnable {
            HologramLinesMenu(messages, api).open(player, moduleId, manager, language)
        })
    }

    private fun lineTypeLabel(player: Player, type: VoxyPointsHologramLineType): String {
        return messages.message(
            player,
            when (type) {
                VoxyPointsHologramLineType.TEXT -> "config_menu.hologram_lines_menu.types.text"
                VoxyPointsHologramLineType.ITEM -> "config_menu.hologram_lines_menu.types.item"
                VoxyPointsHologramLineType.BLOCK -> "config_menu.hologram_lines_menu.types.block"
            }
        )
    }

    private fun formatLanguage(language: String): String {
        return language.trim().lowercase(Locale.ROOT).replace('_', '-').uppercase(Locale.ROOT)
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
