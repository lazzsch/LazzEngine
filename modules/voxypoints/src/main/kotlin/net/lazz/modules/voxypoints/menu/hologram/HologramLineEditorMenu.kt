package net.lazz.modules.voxypoints.menu.hologram

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.voxypoints.hologram.HologramAnimationSupport
import net.lazz.modules.voxypoints.VoxyPointsMessages
import net.lazz.modules.voxypoints.menu.VoxyPointsMenuStyle
import net.lazz.modules.voxypoints.model.VoxyPointsHologramLine
import net.lazz.modules.voxypoints.model.VoxyPointsHologramLineType
import net.lazz.modules.voxypoints.service.VoxyPointsApi
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack
import java.util.Locale

class HologramLineEditorMenu(
    private val messages: VoxyPointsMessages,
    private val api: VoxyPointsApi
) {

    companion object {
        private const val SLOT_STATUS = 4
        private const val SLOT_SMALL = 13
        private const val SLOT_TYPE = 19
        private const val SLOT_CONTENT = 21
        private const val SLOT_MATERIAL = 23
        private const val SLOT_ANIMATION = 25
        private const val SLOT_SPACING = 31
    }

    private var currentLanguage: String = api.getDefaultLanguage()

    fun open(player: Player, moduleId: String, manager: ModuleService, language: String, index: Int) {
        currentLanguage = language
        val controls = CoreMessageResolver(manager.plugin).smartInventory(player)
        val line = currentLine(player, index) ?: return

        val menu = SmartInventory(
            holderName = "voxypoints_hologram_line_$index",
            title = messages.message(
                player,
                "config_menu.hologram_line_menu.title",
                "index" to (index + 1),
                "type" to lineTypeLabel(player, line.type),
                "language" to formatLanguage(currentLanguage)
            ),
            items = emptyList(),
            player = player,
            rows = 6,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "module:$moduleId"),
            backMenuAction = { HologramLinesMenu(messages, api).open(player, moduleId, manager, currentLanguage) },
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
        registerItems(menu, player, moduleId, manager, index)
        renderMenu(menu, player, moduleId, manager, index)
        menu.open()
    }

    private fun registerItems(
        menu: SmartInventory,
        player: Player,
        moduleId: String,
        manager: ModuleService,
        index: Int
    ) {
        menu.setCustomItem(SLOT_STATUS, { buildStatusItem(player, index) })

        menu.setCustomItem(SLOT_TYPE, { buildTypeItem(player, index) }) { click ->
            if (click.click != ClickType.LEFT && click.click != ClickType.RIGHT) return@setCustomItem

            if (!cycleType(index, player)) {
                openLineMissing(player, moduleId, manager)
                return@setCustomItem
            }

            renderMenu(menu, player, moduleId, manager, index)
        }

        menu.setCustomItem(SLOT_CONTENT, { buildContentItem(player, index) }) {
            promptContent(player, moduleId, manager, index)
        }

        menu.setCustomItem(SLOT_MATERIAL, { buildMaterialItem(player, index) }) {
            promptMaterial(player, moduleId, manager, index)
        }

        menu.setCustomItem(SLOT_ANIMATION, { buildAnimationItem(player, index) }) { click ->
            val line = currentLine(player, index) ?: run {
                openLineMissing(player, moduleId, manager)
                return@setCustomItem
            }

            if (line.type == VoxyPointsHologramLineType.TEXT) {
                player.sendMessage(
                    messages.message(
                        player,
                        "config_menu.messages.hologram_line_field_unavailable",
                        "field" to messages.message(player, "config_menu.hologram_line_menu.animation.field"),
                        "type" to lineTypeLabel(player, line.type)
                    )
                )
                return@setCustomItem
            }

            if (click.click == ClickType.SHIFT_LEFT || click.click == ClickType.SHIFT_RIGHT) {
                if (!setAnimation(index, player, null)) {
                    openLineMissing(player, moduleId, manager)
                    return@setCustomItem
                }

                player.sendMessage(messages.message(player, "config_menu.messages.hologram_line_updated"))
                renderMenu(menu, player, moduleId, manager, index)
                return@setCustomItem
            }

            player.closeInventory()
            Bukkit.getScheduler().runTask(api.plugin, Runnable {
                HologramAnimationMenu(messages, api).open(player, moduleId, manager, currentLanguage, index)
            })
        }

        menu.setCustomItem(SLOT_SPACING, { buildSpacingItem(player, index) }) { click ->
            if (click.click == ClickType.MIDDLE) {
                promptSpacing(player, moduleId, manager, index)
                return@setCustomItem
            }

            val delta = when (click.click) {
                ClickType.LEFT -> 0.10
                ClickType.RIGHT -> -0.10
                ClickType.SHIFT_LEFT -> 1.0
                ClickType.SHIFT_RIGHT -> -1.0
                else -> 0.0
            }

            if (delta == 0.0) return@setCustomItem

            if (!adjustSpacing(index, player, delta)) {
                openLineMissing(player, moduleId, manager)
                return@setCustomItem
            }

            player.sendMessage(
                messages.message(
                    player,
                    "config_menu.messages.hologram_line_spacing_updated",
                    "spacing" to formatSpacingValue(currentLine(player, index)?.spacing ?: 0.0)
                )
            )
            renderMenu(menu, player, moduleId, manager, index)
        }

        menu.setCustomItem(SLOT_SMALL, { buildSmallItem(player, index) }) {
            if (!toggleSmall(index, player)) {
                openLineMissing(player, moduleId, manager)
                return@setCustomItem
            }

            renderMenu(menu, player, moduleId, manager, index)
        }

        menu.setControlItem(SmartInventory.SlotType.LEFT_1, { buildMoveUpItem(player, index) }) {
            if (!moveLine(index, -1)) {
                player.sendMessage(messages.message(player, "config_menu.messages.hologram_line_move_failed"))
                return@setControlItem
            }

            val target = (index - 1).coerceAtLeast(0)
            openLater(player, moduleId, manager, target)
        }

        menu.setControlItem(SmartInventory.SlotType.RIGHT_1, { buildMoveDownItem(player, index) }) {
            if (!moveLine(index, 1)) {
                player.sendMessage(messages.message(player, "config_menu.messages.hologram_line_move_failed"))
                return@setControlItem
            }

            openLater(player, moduleId, manager, index + 1)
        }

        menu.setControlItem(SmartInventory.SlotType.RIGHT_2, { buildDeleteItem(player, index) }) { click ->
            if (click.click != ClickType.SHIFT_LEFT && click.click != ClickType.SHIFT_RIGHT) {
                player.sendMessage(messages.message(player, "config_menu.messages.shift_required"))
                return@setControlItem
            }

            if (api.removeNpcHologramLine(currentLanguage, index) == null) {
                openLineMissing(player, moduleId, manager)
                return@setControlItem
            }

            player.sendMessage(
                messages.message(
                    player,
                    "config_menu.messages.hologram_line_removed",
                    "index" to (index + 1)
                )
            )

            openLater(player, moduleId, manager, null)
        }
    }

    private fun renderMenu(
        menu: SmartInventory,
        player: Player,
        moduleId: String,
        manager: ModuleService,
        index: Int
    ) {
        menu.updateItem(SLOT_STATUS, buildStatusItem(player, index))
        menu.updateItem(SLOT_TYPE, buildTypeItem(player, index))
        menu.updateItem(SLOT_CONTENT, buildContentItem(player, index))
        menu.updateItem(SLOT_MATERIAL, buildMaterialItem(player, index))
        menu.updateItem(SLOT_ANIMATION, buildAnimationItem(player, index))
        menu.updateItem(SLOT_SPACING, buildSpacingItem(player, index))
        menu.updateItem(SLOT_SMALL, buildSmallItem(player, index))
    }

    private fun buildStatusItem(player: Player, index: Int): ItemStack {
        val line = currentLine(player, index) ?: return item(
            material = Material.BARRIER,
            name = messages.message(player, "config_menu.hologram_line_menu.missing.name"),
            lore = messages.messageList(player, "config_menu.hologram_line_menu.missing.lore")
        )

        return item(
            material = Material.PAPER,
            name = messages.message(
                player,
                "config_menu.hologram_line_menu.status.name",
                "index" to (index + 1),
                "type" to lineTypeLabel(player, line.type)
            ),
            lore = messages.messageList(
                player,
                "config_menu.hologram_line_menu.status.lore",
                "index" to (index + 1),
                "type" to lineTypeLabel(player, line.type),
                "summary" to colorize(line.summary()),
                "spacing" to line.spacingLabel()
            )
        )
    }

    private fun buildTypeItem(player: Player, index: Int): ItemStack {
        val line = currentLine(player, index)
        val type = line?.type ?: VoxyPointsHologramLineType.TEXT

        return item(
            material = when (type) {
                VoxyPointsHologramLineType.TEXT -> Material.PAPER
                VoxyPointsHologramLineType.ITEM -> Material.CHEST
                VoxyPointsHologramLineType.BLOCK -> Material.STONE
            },
            name = messages.message(
                player,
                "config_menu.hologram_line_menu.type.name",
                "type" to lineTypeLabel(player, type)
            ),
            lore = messages.messageList(
                player,
                "config_menu.hologram_line_menu.type.lore",
                "type" to lineTypeLabel(player, type)
            )
        )
    }

    private fun buildContentItem(player: Player, index: Int): ItemStack {
        val line = currentLine(player, index)
        val type = line?.type ?: VoxyPointsHologramLineType.TEXT
        val value = line?.text?.takeIf { it.trim().isNotEmpty() } ?: "&7(none)"

        if (type == VoxyPointsHologramLineType.ITEM) {
            return unavailableItem(
                player = player,
                material = Material.BARRIER,
                nameKey = "config_menu.hologram_line_menu.content.name",
                field = messages.message(player, "config_menu.hologram_line_menu.content.field"),
                unavailableKey = "config_menu.messages.hologram_line_field_unavailable",
                type = lineTypeLabel(player, type)
            )
        }

        return item(
            material = when (type) {
                VoxyPointsHologramLineType.TEXT -> Material.PAPER
                VoxyPointsHologramLineType.BLOCK -> Material.OAK_SIGN
                VoxyPointsHologramLineType.ITEM -> Material.PAPER
            },
            name = messages.message(
                player,
                "config_menu.hologram_line_menu.content.name",
                "type" to lineTypeLabel(player, type)
            ),
            lore = messages.messageList(
                player,
                "config_menu.hologram_line_menu.content.lore",
                "type" to lineTypeLabel(player, type),
                "value" to colorize(value)
            )
        )
    }

    private fun buildMaterialItem(player: Player, index: Int): ItemStack {
        val line = currentLine(player, index)
        val type = line?.type ?: VoxyPointsHologramLineType.TEXT
        val material = line?.normalizedMaterial(defaultMaterial(type)) ?: defaultMaterial(type)

        if (type == VoxyPointsHologramLineType.TEXT) {
            return unavailableItem(
                player = player,
                material = Material.BARRIER,
                nameKey = "config_menu.hologram_line_menu.material.name",
                field = messages.message(player, "config_menu.hologram_line_menu.material.field"),
                unavailableKey = "config_menu.messages.hologram_line_field_unavailable",
                type = lineTypeLabel(player, type)
            )
        }

        return item(
            material = Material.matchMaterial(material) ?: Material.IRON_INGOT,
            name = messages.message(
                player,
                "config_menu.hologram_line_menu.material.name",
                "type" to lineTypeLabel(player, type)
            ),
            lore = messages.messageList(
                player,
                "config_menu.hologram_line_menu.material.lore",
                "type" to lineTypeLabel(player, type),
                "material" to material
            )
        )
    }

    private fun buildAnimationItem(player: Player, index: Int): ItemStack {
        val line = currentLine(player, index)
        val type = line?.type ?: VoxyPointsHologramLineType.TEXT

        if (type == VoxyPointsHologramLineType.TEXT) {
            return unavailableItem(
                player = player,
                material = Material.BARRIER,
                nameKey = "config_menu.hologram_line_menu.animation.name",
                field = messages.message(player, "config_menu.hologram_line_menu.animation.field"),
                unavailableKey = "config_menu.messages.hologram_line_field_unavailable",
                type = lineTypeLabel(player, type)
            )
        }

        val animation = line?.animation?.takeIf { it.trim().isNotEmpty() }
        val currentAnimation = animation?.let(HologramAnimationSupport::formatAnimationName)
            ?: messages.message(player, "config_menu.hologram_line_menu.animation.none")

        return item(
            material = Material.FIREWORK_ROCKET,
            name = messages.message(
                player,
                "config_menu.hologram_line_menu.animation.name",
                "type" to lineTypeLabel(player, type)
            ),
            lore = messages.messageList(
                player,
                "config_menu.hologram_line_menu.animation.lore",
                "type" to lineTypeLabel(player, type),
                "animation" to currentAnimation
            )
        )
    }

    private fun buildSpacingItem(player: Player, index: Int): ItemStack {
        val line = currentLine(player, index) ?: return item(
            material = Material.BARRIER,
            name = messages.message(player, "config_menu.hologram_line_menu.missing.name"),
            lore = messages.messageList(player, "config_menu.hologram_line_menu.missing.lore")
        )
        val spacing = line.spacing

        return item(
            material = Material.CLOCK,
            name = messages.message(player, "config_menu.hologram_line_menu.spacing.name"),
            lore = messages.messageList(
                player,
                "config_menu.hologram_line_menu.spacing.lore",
                "type" to lineTypeLabel(player, line.type),
                "spacing" to formatSpacingValue(spacing)
            )
        )
    }

    private fun buildSmallItem(player: Player, index: Int): ItemStack {
        val line = currentLine(player, index)
        val type = line?.type ?: VoxyPointsHologramLineType.TEXT
        val enabled = line?.small == true

        if (type != VoxyPointsHologramLineType.BLOCK) {
            return unavailableItem(
                player = player,
                material = Material.BARRIER,
                nameKey = "config_menu.hologram_line_menu.small.name",
                field = messages.message(player, "config_menu.hologram_line_menu.small.field"),
                unavailableKey = "config_menu.messages.hologram_line_field_unavailable",
                type = lineTypeLabel(player, type)
            )
        }

        return item(
            material = if (enabled) Material.ARMOR_STAND else Material.STONE,
            name = messages.message(
                player,
                "config_menu.hologram_line_menu.small.name",
                "type" to lineTypeLabel(player, type)
            ),
            lore = messages.messageList(
                player,
                if (enabled) "config_menu.hologram_line_menu.small.lore.enabled" else "config_menu.hologram_line_menu.small.lore.disabled",
                "type" to lineTypeLabel(player, type),
                "state" to state(player, enabled)
            )
        )
    }

    private fun buildMoveUpItem(player: Player, index: Int): ItemStack {
        return item(
            material = Material.ARROW,
            name = messages.message(player, "config_menu.hologram_line_menu.move_up.name"),
            lore = messages.messageList(player, "config_menu.hologram_line_menu.move_up.lore")
        )
    }

    private fun buildMoveDownItem(player: Player, index: Int): ItemStack {
        return item(
            material = Material.ARROW,
            name = messages.message(player, "config_menu.hologram_line_menu.move_down.name"),
            lore = messages.messageList(player, "config_menu.hologram_line_menu.move_down.lore")
        )
    }

    private fun buildDeleteItem(player: Player, index: Int): ItemStack {
        return item(
            material = Material.BARRIER,
            name = messages.message(player, "config_menu.hologram_line_menu.delete.name"),
            lore = messages.messageList(player, "config_menu.hologram_line_menu.delete.lore")
        )
    }

    private fun promptContent(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        index: Int
    ) {
        val line = currentLine(player, index) ?: return openLineMissing(player, moduleId, manager)
        if (line.type == VoxyPointsHologramLineType.ITEM) {
            player.sendMessage(
                messages.message(
                    player,
                    "config_menu.messages.hologram_line_field_unavailable",
                    "field" to messages.message(player, "config_menu.hologram_line_menu.content.field"),
                    "type" to lineTypeLabel(player, line.type)
                )
            )
            return
        }

        player.closeInventory()
        api.requestInput(
            player,
            messages.message(
                player,
                "config_menu.hologram_line_menu.content.prompt",
                "type" to lineTypeLabel(player, line.type)
            )
        ) { actor, raw ->
            val text = raw.trim()
            val cleared = text == "-" || text.equals("clear", true)
            val updated = line.copy()

            when (line.type) {
                VoxyPointsHologramLineType.TEXT -> {
                    if (text.isBlank() || cleared) {
                        actor.sendMessage(messages.message(actor, "config_menu.messages.invalid_text"))
                        openLater(actor, moduleId, manager, index)
                        return@requestInput
                    }
                    updated.text = text
                }

                VoxyPointsHologramLineType.ITEM -> {
                    return@requestInput
                }

                VoxyPointsHologramLineType.BLOCK -> {
                    updated.text = if (cleared || text.isBlank()) null else text
                }
            }

            if (!saveLine(index, updated, actor, moduleId, manager)) {
                openLineMissing(actor, moduleId, manager)
                return@requestInput
            }

            actor.sendMessage(messages.message(actor, "config_menu.messages.hologram_line_updated"))
            openLater(actor, moduleId, manager, index)
        }
    }

    private fun promptMaterial(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        index: Int
    ) {
        val line = currentLine(player, index) ?: return openLineMissing(player, moduleId, manager)
        if (line.type == VoxyPointsHologramLineType.TEXT) {
            player.sendMessage(
                messages.message(
                    player,
                    "config_menu.messages.hologram_line_field_unavailable",
                    "field" to messages.message(player, "config_menu.hologram_line_menu.material.field"),
                    "type" to lineTypeLabel(player, line.type)
                )
            )
            return
        }

        player.closeInventory()
        api.requestInput(
            player,
            messages.message(
                player,
                "config_menu.hologram_line_menu.material.prompt",
                "type" to lineTypeLabel(player, line.type)
            )
        ) { actor, raw ->
            val updated = line.copy()
            val material = parseMaterial(raw)

            updated.material = material?.name

            if (!saveLine(index, updated, actor, moduleId, manager)) {
                openLineMissing(actor, moduleId, manager)
                return@requestInput
            }

            actor.sendMessage(
                messages.message(
                    actor,
                    "config_menu.messages.hologram_line_material_updated",
                    "material" to (material?.name ?: defaultMaterial(line.type))
                )
            )
            openLater(actor, moduleId, manager, index)
        }
    }

    private fun cycleType(
        index: Int,
        player: Player
    ): Boolean {
        val line = currentLine(player, index) ?: return false
        val nextType = when (line.type) {
            VoxyPointsHologramLineType.TEXT -> VoxyPointsHologramLineType.ITEM
            VoxyPointsHologramLineType.ITEM -> VoxyPointsHologramLineType.BLOCK
            VoxyPointsHologramLineType.BLOCK -> VoxyPointsHologramLineType.TEXT
        }

        val updated = line.copy(type = nextType)
        when (nextType) {
            VoxyPointsHologramLineType.TEXT -> {
                updated.text = updated.text ?: line.text
                updated.animation = null
                updated.small = false
                if (updated.material == null) {
                    updated.material = "PAPER"
                }
            }

            VoxyPointsHologramLineType.ITEM -> {
                updated.text = null
                updated.small = false
                if (updated.material == null) {
                    updated.material = "PAPER"
                }
            }

            VoxyPointsHologramLineType.BLOCK -> {
                updated.text = null
                updated.animation = updated.animation?.takeIf { it.trim().isNotEmpty() }
                updated.small = false
                if (updated.material == null) {
                    updated.material = "STONE"
                }
            }
        }

        return saveLine(index, updated, player, null, null)
    }

    private fun toggleSmall(
        index: Int,
        player: Player
    ): Boolean {
        val line = currentLine(player, index) ?: return false
        if (line.type != VoxyPointsHologramLineType.BLOCK) {
            player.sendMessage(
                messages.message(
                    player,
                    "config_menu.messages.hologram_line_field_unavailable",
                    "field" to messages.message(player, "config_menu.hologram_line_menu.small.field"),
                    "type" to lineTypeLabel(player, line.type)
                )
            )
            return false
        }

        val updated = line.copy(small = !line.small)
        return saveLine(index, updated, player, null, null)
    }

    private fun adjustSpacing(
        index: Int,
        player: Player,
        delta: Double
    ): Boolean {
        val line = currentLine(player, index) ?: return false
        val updated = line.copy(spacing = line.spacing + delta)
        return saveLine(index, updated, player, null, null)
    }

    private fun setAnimation(
        index: Int,
        player: Player,
        animation: String?
    ): Boolean {
        val line = currentLine(player, index) ?: return false
        if (line.type == VoxyPointsHologramLineType.TEXT) {
            return false
        }

        val updated = line.copy(animation = animation)
        return saveLine(index, updated, player, null, null)
    }

    private fun promptSpacing(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        index: Int
    ) {
        val line = currentLine(player, index) ?: return openLineMissing(player, moduleId, manager)

        player.closeInventory()
        api.requestInput(
            player,
            messages.message(
                player,
                "config_menu.hologram_line_menu.spacing.prompt",
                "type" to lineTypeLabel(player, line.type),
                "spacing" to formatSpacingValue(line.spacing)
            )
        ) { actor, raw ->
            val text = raw.trim()
            val cleared = text.isBlank() || text == "-" || text.equals("clear", true) || text.equals("none", true)
            val spacing = when {
                cleared -> 0.0
                else -> text.toDoubleOrNull()
            }

            if (!cleared && spacing == null) {
                actor.sendMessage(messages.message(actor, "config_menu.messages.invalid_number"))
                openLater(actor, moduleId, manager, index)
                return@requestInput
            }

            val updated = line.copy(spacing = spacing ?: 0.0)
            if (!saveLine(index, updated, actor, moduleId, manager)) {
                openLineMissing(actor, moduleId, manager)
                return@requestInput
            }

            actor.sendMessage(
                messages.message(
                    actor,
                    "config_menu.messages.hologram_line_spacing_updated",
                    "spacing" to formatSpacingValue(updated.spacing)
                )
            )
            openLater(actor, moduleId, manager, index)
        }
    }

    private fun moveLine(
        index: Int,
        delta: Int
    ): Boolean {
        return api.moveNpcHologramLine(currentLanguage, index, index + delta)
    }

    private fun saveLine(
        index: Int,
        line: VoxyPointsHologramLine,
        player: Player,
        moduleId: String?,
        manager: ModuleService?
    ): Boolean {
        return api.updateNpcHologramLine(currentLanguage, index, line)
    }

    private fun currentLine(
        player: Player,
        index: Int
    ): VoxyPointsHologramLine? {
        return api.getNpcHologramLine(currentLanguage, index)
    }

    private fun openLater(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        index: Int?
    ) {
        player.closeInventory()
        Bukkit.getScheduler().runTask(api.plugin, Runnable {
            if (index == null) {
                HologramLinesMenu(messages, api).open(player, moduleId, manager, currentLanguage)
            } else {
                open(player, moduleId, manager, currentLanguage, index)
            }
        })
    }

    private fun openLineMissing(
        player: Player,
        moduleId: String,
        manager: ModuleService
    ) {
        player.sendMessage(messages.message(player, "config_menu.messages.hologram_line_missing"))
        openLater(player, moduleId, manager, null)
    }

    private fun parseMaterial(raw: String): Material? {
        val normalized = raw.trim()
        if (normalized.isBlank() || normalized == "-" || normalized.equals("clear", true)) {
            return null
        }

        val candidate = normalized.substringAfter(':', normalized)
            .trim()
            .uppercase(Locale.ROOT)

        return Material.matchMaterial(candidate)
            ?.takeIf { it != Material.AIR }
    }

    private fun defaultMaterial(type: VoxyPointsHologramLineType): String {
        return when (type) {
            VoxyPointsHologramLineType.TEXT -> "PAPER"
            VoxyPointsHologramLineType.ITEM -> "PAPER"
            VoxyPointsHologramLineType.BLOCK -> "STONE"
        }
    }

    private fun unavailableItem(
        player: Player,
        material: Material,
        nameKey: String,
        field: String,
        unavailableKey: String,
        type: String
    ): ItemStack {
        return item(
            material = material,
            name = messages.message(player, nameKey, "type" to type),
            lore = messages.messageList(
                player,
                unavailableKey,
                "field" to field,
                "type" to type
            )
        )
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

    private fun colorize(value: String): String {
        return ChatColor.translateAlternateColorCodes('&', value)
    }

    private fun state(player: Player, enabled: Boolean): String {
        return messages.message(
            player,
            if (enabled) "config_menu.state.enabled" else "config_menu.state.disabled"
        )
    }

    private fun formatSpacingValue(value: Double): String {
        return if (kotlin.math.abs(value) < 0.000001) {
            "0.00"
        } else {
            String.format(Locale.US, "%+.2f", value)
        }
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
