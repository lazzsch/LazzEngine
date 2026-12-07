package net.lazz.modules.voxypoints.menu.hologram

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.voxypoints.VoxyPointsMessages
import net.lazz.modules.voxypoints.menu.VoxyPointsMenuStyle
import net.lazz.modules.voxypoints.model.VoxyPointsHologramLine
import net.lazz.modules.voxypoints.model.VoxyPointsHologramLineType
import net.lazz.modules.voxypoints.service.VoxyPointsApi
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.Locale

class HologramLinesMenu(
    private val messages: VoxyPointsMessages,
    private val api: VoxyPointsApi
) {

    companion object {
        private const val SLOT_STATUS = 4
        private const val SLOT_EMPTY_STATE = 22
    }

    fun open(player: Player, moduleId: String, manager: ModuleService, language: String) {
        val controls = CoreMessageResolver(manager.plugin).smartInventory(player)

        val menu = SmartInventory(
            holderName = "voxypoints_hologram_lines",
            title = messages.message(
                player,
                "config_menu.hologram_lines_menu.title",
                "language" to formatLanguage(language)
            ),
            items = emptyList(),
            player = player,
            rows = 6,
            isPaginated = false,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "module:$moduleId"),
            backMenuAction = { HologramLanguagesMenu(messages, api).open(player, moduleId, manager) },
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
        registerLineItems(menu, player, moduleId, manager, language)

        menu.setControlItem(SmartInventory.SlotType.LEFT_1, { buildAddTextItem(player, language) }) {
            if (!canAddMoreLines(language)) {
                notifyLineLimitReached(player)
                return@setControlItem
            }

            promptTextLine(player, moduleId, manager, language)
        }

        menu.setControlItem(SmartInventory.SlotType.LEFT_2, { buildAddItemLineItem(player, language) }) {
            if (!canAddMoreLines(language)) {
                notifyLineLimitReached(player)
                return@setControlItem
            }

            createDefaultLine(player, moduleId, manager, language, VoxyPointsHologramLine.defaultItem())
        }

        menu.setControlItem(SmartInventory.SlotType.RIGHT_1, { buildAddBlockLineItem(player, language) }) {
            if (!canAddMoreLines(language)) {
                notifyLineLimitReached(player)
                return@setControlItem
            }

            createDefaultLine(player, moduleId, manager, language, VoxyPointsHologramLine.defaultBlock())
        }

        menu.setCustomItem(SLOT_STATUS, { buildStatusItem(player, language) })

        menu.open()
    }

    private fun registerLineItems(
        menu: SmartInventory,
        player: Player,
        moduleId: String,
        manager: ModuleService,
        language: String
    ) {
        val lineCount = api.getNpcHologramLineCount(language)
        val slots = HologramMenuSlots.lineSlots()

        if (lineCount <= 0) {
            menu.setCustomItem(
                SLOT_EMPTY_STATE,
                {
                    item(
                        material = Material.BARRIER,
                        name = messages.message(player, "config_menu.hologram_lines_menu.none.name"),
                        lore = messages.messageList(player, "config_menu.hologram_lines_menu.none.lore")
                    )
                }
            )
            return
        }

        slots.forEachIndexed { index, slot ->
            if (index >= lineCount) {
                return@forEachIndexed
            }

            val line = api.getNpcHologramLine(language, index)
                ?: VoxyPointsHologramLine.defaultText("(invalid)")

            menu.setCustomItem(
                slot,
                item(
                    material = line.previewMaterial(),
                    name = messages.message(
                        player,
                        "config_menu.hologram_lines_menu.item.name",
                        "index" to (index + 1),
                        "type" to lineTypeLabel(player, line.type)
                    ),
                    lore = messages.messageList(
                        player,
                        "config_menu.hologram_lines_menu.item.lore",
                        "type" to lineTypeLabel(player, line.type),
                        "summary" to colorize(line.summary()),
                        "index" to (index + 1)
                    )
                )
            ) { event ->
                when {
                    event.isShiftClick && event.isLeftClick -> deleteLine(player, moduleId, manager, language, index)
                    event.isShiftClick && event.isRightClick -> moveLine(player, moduleId, manager, language, index, 1)
                    event.isRightClick -> moveLine(player, moduleId, manager, language, index, -1)
                    else -> openLineEditor(player, moduleId, manager, language, index)
                }
            }
        }
    }

    private fun buildStatusItem(player: Player, language: String): ItemStack {
        return item(
            material = Material.PAPER,
            name = messages.message(
                player,
                "config_menu.hologram_lines_menu.status.name",
                "language" to formatLanguage(language)
            ),
            lore = messages.messageList(
                player,
                "config_menu.hologram_lines_menu.status.lore",
                "language" to formatLanguage(language),
                "lines" to api.getNpcHologramLineCount(language),
                "max" to api.getNpcHologramMaxLineCount(),
                "enabled" to state(player, api.isNpcHologramEnabled()),
                "offset" to formatOffset(api.getNpcHologramOffset())
            )
        )
    }

    private fun buildAddTextItem(player: Player, language: String): ItemStack {
        return item(
            material = if (canAddMoreLines(language)) Material.PAPER else Material.RED_WOOL,
            name = messages.message(player, "config_menu.hologram_lines_menu.add_text.name"),
            lore = if (canAddMoreLines(language)) {
                messages.messageList(player, "config_menu.hologram_lines_menu.add_text.lore")
            } else {
                messages.messageList(player, "config_menu.hologram_lines_menu.limit_reached")
            }
        )
    }

    private fun buildAddItemLineItem(player: Player, language: String): ItemStack {
        return item(
            material = if (canAddMoreLines(language)) Material.CHEST else Material.RED_WOOL,
            name = messages.message(player, "config_menu.hologram_lines_menu.add_item.name"),
            lore = if (canAddMoreLines(language)) {
                messages.messageList(player, "config_menu.hologram_lines_menu.add_item.lore")
            } else {
                messages.messageList(player, "config_menu.hologram_lines_menu.limit_reached")
            }
        )
    }

    private fun buildAddBlockLineItem(player: Player, language: String): ItemStack {
        return item(
            material = if (canAddMoreLines(language)) Material.STONE else Material.RED_WOOL,
            name = messages.message(player, "config_menu.hologram_lines_menu.add_block.name"),
            lore = if (canAddMoreLines(language)) {
                messages.messageList(player, "config_menu.hologram_lines_menu.add_block.lore")
            } else {
                messages.messageList(player, "config_menu.hologram_lines_menu.limit_reached")
            }
        )
    }

    private fun promptTextLine(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        language: String
    ) {
        player.closeInventory()
        api.requestInput(
            player,
            messages.message(player, "config_menu.hologram_lines_menu.add_text.prompt")
        ) { actor, raw ->
            val texts = splitTextEntries(raw)
            val remaining = remainingLineSlots(language)

            if (remaining <= 0) {
                notifyLineLimitReached(actor)
                Bukkit.getScheduler().runTask(api.plugin, Runnable {
                    open(actor, moduleId, manager, language)
                })
                return@requestInput
            }

            if (texts.isEmpty()) {
                actor.sendMessage(messages.message(actor, "config_menu.messages.invalid_text"))
            } else {
                val acceptedTexts = texts.take(remaining)
                val droppedCount = texts.size - acceptedTexts.size
                val index = if (texts.size == 1) {
                    api.addNpcHologramLine(language, acceptedTexts.first())
                } else {
                    api.addNpcHologramLines(language, acceptedTexts)
                }

                if (index >= 0) {
                    actor.sendMessage(
                        messages.message(
                            actor,
                            if (acceptedTexts.size == 1) {
                                "config_menu.messages.hologram_line_added"
                            } else {
                                "config_menu.messages.hologram_lines_added"
                            },
                            "index" to (index + 1),
                            "count" to acceptedTexts.size
                        )
                    )

                    if (droppedCount > 0) {
                        notifyLineLimitReached(actor)
                    }

                    Bukkit.getScheduler().runTask(api.plugin, Runnable {
                        HologramLineEditorMenu(messages, api).open(actor, moduleId, manager, language, index)
                    })
                    return@requestInput
                }
            }

            Bukkit.getScheduler().runTask(api.plugin, Runnable {
                open(actor, moduleId, manager, language)
            })
        }
    }

    private fun splitTextEntries(raw: String): List<String> {
        return raw
            .replace("\r\n", "\n")
            .split('|', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "-" && !it.equals("clear", ignoreCase = true) }
    }

    private fun createDefaultLine(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        language: String,
        line: VoxyPointsHologramLine
    ) {
        val index = api.addNpcHologramLine(language, line.toConfigValue())
        if (index < 0) {
            notifyLineLimitReached(player)
            Bukkit.getScheduler().runTask(api.plugin, Runnable {
                open(player, moduleId, manager, language)
            })
            return
        }

        player.sendMessage(
            messages.message(
                player,
                "config_menu.messages.hologram_line_added",
                "index" to (index + 1)
            )
        )

        player.closeInventory()
        Bukkit.getScheduler().runTask(api.plugin, Runnable {
            HologramLineEditorMenu(messages, api).open(player, moduleId, manager, language, index)
        })
    }

    private fun openLineEditor(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        language: String,
        index: Int
    ) {
        player.closeInventory()
        Bukkit.getScheduler().runTask(api.plugin, Runnable {
            HologramLineEditorMenu(messages, api).open(player, moduleId, manager, language, index)
        })
    }

    private fun deleteLine(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        language: String,
        index: Int
    ) {
        if (api.removeNpcHologramLine(language, index) == null) return

        player.sendMessage(
            messages.message(
                player,
                "config_menu.messages.hologram_line_removed",
                "index" to (index + 1)
            )
        )

        reopenLinesMenu(player, moduleId, manager, language)
    }

    private fun moveLine(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        language: String,
        index: Int,
        delta: Int
    ) {
        val target = index + delta
        if (!api.moveNpcHologramLine(language, index, target)) {
            player.sendMessage(messages.message(player, "config_menu.messages.hologram_line_move_failed"))
            return
        }

        player.sendMessage(
            messages.message(
                player,
                if (delta < 0) "config_menu.messages.hologram_line_moved_up" else "config_menu.messages.hologram_line_moved_down",
                "index" to (index + 1)
            )
        )

        reopenLinesMenu(player, moduleId, manager, language)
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

    private fun canAddMoreLines(language: String): Boolean {
        return api.getNpcHologramLineCount(language) < api.getNpcHologramMaxLineCount()
    }

    private fun remainingLineSlots(language: String): Int {
        return (api.getNpcHologramMaxLineCount() - api.getNpcHologramLineCount(language)).coerceAtLeast(0)
    }

    private fun notifyLineLimitReached(player: Player) {
        player.sendMessage(messages.message(player, "config_menu.messages.hologram_line_limit_reached"))
    }

    private fun reopenLinesMenu(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        language: String
    ) {
        player.closeInventory()
        Bukkit.getScheduler().runTask(api.plugin, Runnable {
            open(player, moduleId, manager, language)
        })
    }

    private fun colorize(value: String): String {
        return ChatColor.translateAlternateColorCodes('&', value)
    }

    private fun state(player: Player, enabled: Boolean): String {
        return messages.message(
            player,
            if (enabled) "config_menu.state.enabled" else "config_menu.state.disabled"
        )
    }

    private fun formatOffset(value: Double): String {
        return String.format(Locale.US, "%.2f", value)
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
