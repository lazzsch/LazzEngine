package net.lazz.core.services.restart.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.restart.RestartService
import net.lazz.core.services.smartiventory.SmartInventory
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import java.time.format.DateTimeFormatter

class RestartSchedulesMenu(
    private val restartService: RestartService
) {

    private val messages = CoreMessageResolver(restartService.plugin)
    private val timeKey = NamespacedKey(restartService.plugin, "restart_time")
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun open(player: Player) {
        val controls = messages.smartInventory(player)

        val menu = SmartInventory(
            holderName = "restart_schedules",
            title = messages.get(player, "restart.menu.schedules.title"),
            items = emptyList(),
            player = player,
            isPaginated = true,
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

        menu.setItemsProvider {
            restartService.getRestartTimes()
                .map { time -> createScheduleItem(player, time) }
                .ifEmpty { listOf(createEmptyItem(player)) }
        }

        menu.setItemClickHandler { event, item, _ ->
            val raw = item.itemMeta?.persistentDataContainer?.get(timeKey, PersistentDataType.STRING)
                ?: return@setItemClickHandler

            val time = runCatching { java.time.LocalTime.parse(raw, timeFormatter) }.getOrNull()
                ?: return@setItemClickHandler

            if (event.isShiftClick) {
                if (restartService.removeRestartTime(time)) {
                    player.sendMessage(
                        messages.get(
                            player,
                            "restart.menu.schedules.removed",
                            "time" to raw
                        )
                    )
                } else {
                    player.sendMessage(messages.get(player, "restart.menu.schedules.not_found"))
                }

                menu.refresh()
                return@setItemClickHandler
            }

            player.sendMessage(
                messages.get(
                    player,
                    "restart.menu.schedules.info",
                    "time" to raw
                )
            )
        }

        menu.open()
    }

    private fun createScheduleItem(player: Player, time: java.time.LocalTime): ItemStack {
        return ItemStack(Material.CLOCK).apply {
            val meta = itemMeta ?: return@apply
            val raw = time.format(timeFormatter)
            meta.setDisplayName(messages.get(player, "restart.menu.schedules.item.name", "time" to raw))
            meta.lore = listOf(
                messages.get(player, "restart.menu.schedules.item.lore", "time" to raw),
                "",
                messages.get(player, "restart.menu.schedules.item.shift"),
                messages.get(player, "restart.menu.schedules.item.click")
            )
            meta.persistentDataContainer.set(timeKey, PersistentDataType.STRING, raw)
            itemMeta = meta
        }
    }

    private fun createEmptyItem(player: Player): ItemStack {
        return ItemStack(Material.BARRIER).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(messages.get(player, "restart.menu.schedules.empty.name"))
            meta.lore = messages.getList(player, "restart.menu.schedules.empty.lore")
            itemMeta = meta
        }
    }
}
