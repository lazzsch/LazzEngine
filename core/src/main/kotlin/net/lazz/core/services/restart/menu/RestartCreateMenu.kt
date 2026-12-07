package net.lazz.core.services.restart.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.restart.RestartService
import net.lazz.core.services.smartiventory.SmartInventory
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class RestartCreateMenu(
    private val restartService: RestartService
) {

    private val messages = CoreMessageResolver(restartService.plugin)
    private val previewFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private var selectedHour: Int = LocalTime.now().hour
    private var selectedMinute: Int = LocalTime.now().minute

    fun open(player: Player) {
        val controls = messages.smartInventory(player)

        val menu = SmartInventory(
            holderName = "restart_create",
            title = messages.get(player, "restart.menu.create.title"),
            items = emptyList(),
            player = player,
            rows = 6,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("restart"),
            backMenuAction = { RestartMenu(restartService).open(player) },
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

        fun refreshSelection() {
            menu.updateItem(4, createPreviewItem(player))
            menu.updateItem(20, createHourItem(player))
            menu.updateItem(24, createMinuteItem(player))
            menu.updateItem(31, createConfirmItem(player))
        }

        fun adjustHour(delta: Int) {
            selectedHour = floorMod(selectedHour + delta, 24)
            refreshSelection()
        }

        fun adjustMinute(delta: Int) {
            selectedMinute = floorMod(selectedMinute + delta, 60)
            refreshSelection()
        }

        menu.setCustomItem(4, { createPreviewItem(player) })

        menu.setCustomItem(20, { createHourItem(player) }) { event ->
            val delta = clickDelta(event.isLeftClick, event.isRightClick, event.isShiftClick)
                ?: return@setCustomItem

            adjustHour(delta)
        }

        menu.setCustomItem(24, { createMinuteItem(player) }) { event ->
            val delta = clickDelta(event.isLeftClick, event.isRightClick, event.isShiftClick)
                ?: return@setCustomItem

            adjustMinute(delta)
        }

        menu.setCustomItem(31, { createConfirmItem(player) }) { event ->
            if (!event.isShiftClick) {
                player.sendMessage(messages.get(player, "restart.menu.confirm_shift"))
                return@setCustomItem
            }

            val time = LocalTime.of(selectedHour, selectedMinute).withSecond(0).withNano(0)

            if (restartService.getRestartTimes().any { it == time }) {
                player.sendMessage(
                    messages.get(
                        player,
                        "restart.menu.create.exists",
                        "time" to time.format(previewFormatter)
                    )
                )
                return@setCustomItem
            }

            if (restartService.addRestartTime(time)) {
                player.sendMessage(
                    messages.get(
                        player,
                        "restart.menu.create.added",
                        "time" to time.format(previewFormatter)
                    )
                )
                refreshSelection()
            }
        }

        menu.open()
    }

    private fun createPreviewItem(player: Player): ItemStack {
        val time = LocalTime.of(selectedHour, selectedMinute)
        val timeText = time.format(previewFormatter)
        val duplicate = restartService.getRestartTimes().any { it.hour == time.hour && it.minute == time.minute }

        return createItem(
            if (duplicate) Material.RED_DYE else Material.LIME_DYE,
            messages.get(player, "restart.menu.create.preview.name", "time" to timeText),
            listOf(
                "",
                messages.get(player, "restart.menu.create.preview.count", "count" to restartService.getRestartTimes().size),
                messages.get(
                    player,
                    "restart.menu.create.preview.state",
                    "state" to if (duplicate) {
                        messages.get(player, "restart.menu.create.preview.duplicate")
                    } else {
                        messages.get(player, "restart.menu.create.preview.available")
                    }
                ),
                ""
            )
        )
    }

    private fun createHourItem(player: Player): ItemStack {
        val value = format2(selectedHour)

        return createItem(
            Material.CLOCK,
            messages.get(player, "restart.menu.create.hour.name", "value" to value),
            listOf(
                messages.get(player, "restart.menu.create.hour.lore", "value" to value),
                "",
                messages.get(player, "restart.menu.create.hour.left"),
                messages.get(player, "restart.menu.create.hour.right"),
                messages.get(player, "restart.menu.create.hour.shift")
            )
        )
    }

    private fun createMinuteItem(player: Player): ItemStack {
        val value = format2(selectedMinute)

        return createItem(
            Material.CLOCK,
            messages.get(player, "restart.menu.create.minute.name", "value" to value),
            listOf(
                messages.get(player, "restart.menu.create.minute.lore", "value" to value),
                "",
                messages.get(player, "restart.menu.create.minute.left"),
                messages.get(player, "restart.menu.create.minute.right"),
                messages.get(player, "restart.menu.create.minute.shift")
            )
        )
    }

    private fun createConfirmItem(player: Player): ItemStack {
        val time = LocalTime.of(selectedHour, selectedMinute).format(previewFormatter)

        return createItem(
            Material.EMERALD,
            messages.get(player, "restart.menu.create.confirm.name"),
            listOf(
                messages.get(player, "restart.menu.create.confirm.lore", "time" to time),
                "",
                messages.get(player, "restart.menu.confirm_shift")
            )
        )
    }

    private fun createItem(material: Material, name: String, lore: List<String>): ItemStack {
        return ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(name)
            meta.lore = lore
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS)
            itemMeta = meta
        }
    }

    private fun format2(value: Int): String = value.toString().padStart(2, '0')

    private fun clickDelta(left: Boolean, right: Boolean, shift: Boolean): Int? {
        return when {
            left && shift -> 10
            right && shift -> -10
            left -> 1
            right -> -1
            else -> null
        }
    }

    private fun floorMod(value: Int, mod: Int): Int {
        val result = value % mod
        return if (result < 0) result + mod else result
    }
}
