package net.lazz.modules.voxypoints.menu.hologram

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.voxypoints.VoxyPointsMessages
import net.lazz.modules.voxypoints.menu.ConfigOptionsMenu
import net.lazz.modules.voxypoints.menu.VoxyPointsMenuStyle
import net.lazz.modules.voxypoints.service.VoxyPointsApi
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack
import java.util.Locale

class HologramConfigMenu(
    private val messages: VoxyPointsMessages,
    private val api: VoxyPointsApi
) {

    companion object {
        private const val SLOT_STATUS = 4
        private const val SLOT_ENABLED = 20
        private const val SLOT_OFFSET = 22
        private const val SLOT_LINES = 24
        private const val SLOT_RESET_OFFSET = 29
        private const val SLOT_RESET_LINES = 31
    }

    fun open(player: Player, moduleId: String, manager: ModuleService) {
        val controls = CoreMessageResolver(manager.plugin).smartInventory(player)
        val language = api.getPlayerLanguage(player)

        val menu = SmartInventory(
            holderName = "voxypoints_hologram",
            title = messages.message(
                player,
                "config_menu.hologram_menu.title",
                "language" to formatLanguage(language)
            ),
            items = emptyList(),
            player = player,
            rows = 6,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "module:$moduleId"),
            backMenuAction = { ConfigOptionsMenu(messages, api).open(player, moduleId, manager) },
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
        registerItems(menu, player, moduleId, manager)
        renderMenu(menu, player)
        menu.open()
    }

    private fun registerItems(
        menu: SmartInventory,
        player: Player,
        moduleId: String,
        manager: ModuleService
    ) {
        menu.setCustomItem(SLOT_STATUS, { buildStatusItem(player) })

        menu.setCustomItem(SLOT_ENABLED, { buildEnabledItem(player) }) {
            val enabled = api.toggleNpcHologramEnabled()

            player.sendMessage(
                messages.message(
                    player,
                    if (enabled) "config_menu.messages.hologram_enabled" else "config_menu.messages.hologram_disabled"
                )
            )

            renderMenu(menu, player)
        }

        menu.setCustomItem(SLOT_OFFSET, { buildOffsetItem(player) }) { click ->
            when (click.click) {
                ClickType.LEFT -> adjustOffset(player, menu, 0.25)
                ClickType.RIGHT -> adjustOffset(player, menu, -0.25)
                ClickType.SHIFT_LEFT -> adjustOffset(player, menu, 1.0)
                ClickType.SHIFT_RIGHT -> adjustOffset(player, menu, -1.0)
                ClickType.MIDDLE -> promptOffset(player, moduleId, manager)
                else -> Unit
            }
        }

        menu.setCustomItem(SLOT_LINES, { buildLinesItem(player) }) {
            player.closeInventory()
            Bukkit.getScheduler().runTask(api.plugin, Runnable {
                HologramLanguagesMenu(messages, api).open(player, moduleId, manager)
            })
        }

        menu.setCustomItem(SLOT_RESET_OFFSET, { buildResetOffsetItem(player) }) { click ->
            if (click.click != ClickType.SHIFT_LEFT && click.click != ClickType.SHIFT_RIGHT) {
                player.sendMessage(messages.message(player, "config_menu.messages.shift_required"))
                return@setCustomItem
            }

            val value = api.resetNpcHologramOffset()
            player.sendMessage(
                messages.message(
                    player,
                    "config_menu.messages.hologram_offset_reset",
                    "offset" to formatOffset(value)
                )
            )
            renderMenu(menu, player)
        }

        menu.setCustomItem(SLOT_RESET_LINES, { buildResetLinesItem(player) }) { click ->
            if (click.click != ClickType.SHIFT_LEFT && click.click != ClickType.SHIFT_RIGHT) {
                player.sendMessage(messages.message(player, "config_menu.messages.shift_required"))
                return@setCustomItem
            }

            val playerLanguage = api.getPlayerLanguage(player)
            api.resetNpcHologramLines(playerLanguage)
            player.sendMessage(
                messages.message(
                    player,
                    "config_menu.messages.hologram_lines_reset",
                    "language" to formatLanguage(playerLanguage)
                )
            )
            renderMenu(menu, player)
        }
    }

    private fun renderMenu(menu: SmartInventory, player: Player) {
        menu.updateItem(SLOT_STATUS, buildStatusItem(player))
        menu.updateItem(SLOT_ENABLED, buildEnabledItem(player))
        menu.updateItem(SLOT_OFFSET, buildOffsetItem(player))
        menu.updateItem(SLOT_LINES, buildLinesItem(player))
        menu.updateItem(SLOT_RESET_OFFSET, buildResetOffsetItem(player))
        menu.updateItem(SLOT_RESET_LINES, buildResetLinesItem(player))
    }

    private fun buildStatusItem(player: Player): ItemStack {
        val language = api.getPlayerLanguage(player)

        return item(
            material = Material.PAPER,
            name = messages.message(
                player,
                "config_menu.hologram_menu.status.name",
                "language" to formatLanguage(language)
            ),
            lore = messages.messageList(
                player,
                "config_menu.hologram_menu.status.lore",
                "enabled" to state(player, api.isNpcHologramEnabled()),
                "available" to state(player, api.isNpcHologramAvailable()),
                "offset" to formatOffset(api.getNpcHologramOffset()),
                "lines" to api.getNpcHologramLineCount(language),
                "language" to formatLanguage(language)
            )
        )
    }

    private fun buildEnabledItem(player: Player): ItemStack {
        val enabled = api.isNpcHologramEnabled()

        return item(
            material = if (enabled) Material.ARMOR_STAND else Material.PAPER,
            name = messages.message(player, "config_menu.hologram_menu.enabled.name"),
            lore = messages.messageList(
                player,
                if (enabled) "config_menu.hologram_menu.enabled.lore.enabled" else "config_menu.hologram_menu.enabled.lore.disabled",
                "state" to state(player, enabled)
            )
        )
    }

    private fun buildOffsetItem(player: Player): ItemStack {
        val offset = formatOffset(api.getNpcHologramOffset())

        return item(
            material = Material.ARROW,
            name = messages.message(player, "config_menu.hologram_menu.offset.name"),
            lore = messages.messageList(
                player,
                "config_menu.hologram_menu.offset.lore",
                "offset" to offset
            )
        )
    }

    private fun buildLinesItem(player: Player): ItemStack {
        val language = api.getPlayerLanguage(player)
        val lines = api.getNpcHologramLineCount(language)
        val available = state(player, api.isNpcHologramAvailable())

        return item(
            material = Material.BOOK,
            name = messages.message(
                player,
                "config_menu.hologram_menu.lines.name",
                "language" to formatLanguage(language)
            ),
            lore = messages.messageList(
                player,
                "config_menu.hologram_menu.lines.lore",
                "lines" to lines,
                "available" to available,
                "language" to formatLanguage(language)
            )
        )
    }

    private fun buildResetOffsetItem(player: Player): ItemStack {
        return item(
            material = Material.REPEATER,
            name = messages.message(player, "config_menu.hologram_menu.reset_offset.name"),
            lore = messages.messageList(player, "config_menu.hologram_menu.reset_offset.lore")
        )
    }

    private fun buildResetLinesItem(player: Player): ItemStack {
        val language = api.getPlayerLanguage(player)

        return item(
            material = Material.BARRIER,
            name = messages.message(player, "config_menu.hologram_menu.reset_lines.name"),
            lore = messages.messageList(
                player,
                "config_menu.hologram_menu.reset_lines.lore",
                "language" to formatLanguage(language)
            )
        )
    }

    private fun adjustOffset(
        player: Player,
        menu: SmartInventory,
        delta: Double
    ) {
        val value = api.adjustNpcHologramOffset(delta)
        player.sendMessage(
            messages.message(
                player,
                "config_menu.messages.hologram_offset_updated",
                "offset" to formatOffset(value)
            )
        )
        renderMenu(menu, player)
    }

    private fun promptOffset(
        player: Player,
        moduleId: String,
        manager: ModuleService
    ) {
        player.closeInventory()
        api.requestInput(
            player,
            messages.message(player, "config_menu.hologram_menu.offset.prompt")
        ) { actor, raw ->
            val normalized = raw.replace(',', '.').trim()
            val value = normalized.toDoubleOrNull()

            if (value == null) {
                actor.sendMessage(messages.message(actor, "config_menu.messages.invalid_number"))
            } else {
                val offset = api.setNpcHologramOffset(value)
                actor.sendMessage(
                    messages.message(
                        actor,
                        "config_menu.messages.hologram_offset_updated",
                        "offset" to formatOffset(offset)
                    )
                )
            }

            Bukkit.getScheduler().runTask(api.plugin, Runnable {
                open(actor, moduleId, manager)
            })
        }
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
