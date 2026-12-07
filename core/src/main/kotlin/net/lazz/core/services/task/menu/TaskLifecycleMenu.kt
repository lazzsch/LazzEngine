package net.lazz.core.services.task.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.core.services.task.TaskService
import net.lazz.core.services.task.monitor.TaskLifecycleEvent
import net.lazz.core.services.task.monitor.TaskLifecycleState
import net.lazz.core.services.task.monitor.TaskRuntimeType
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class TaskLifecycleMenu(private val taskService: TaskService) {

    private val plugin = taskService.plugin
    private val messages = CoreMessageResolver(plugin)
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

    fun open(player: Player) {
        val controls = messages.smartInventory(player)

        val menu = SmartInventory(
            holderName = "tasks_lifecycle",
            title = messages.get(player, "tasks.menu.lifecycle.title"),
            items = emptyList(),
            player = player,
            isPaginated = true,
            rows = 6,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("tasks"),
            backMenuAction = { TaskMenu(taskService).open(player) },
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

        menu.setItemsProvider { buildEntries(player) }
        menu.open()
    }

    private fun buildEntries(player: Player): List<ItemStack> {
        val events = taskService.getLifecycleEvents()

        return events.mapIndexed { index, event ->
            createEventItem(player, index + 1, event)
        }.ifEmpty {
            listOf(createEmptyItem(player))
        }
    }

    private fun createEventItem(player: Player, index: Int, event: TaskLifecycleEvent): ItemStack {
        val prettyName = event.name.replace('_', ' ')
        val lore = buildList {
            add(messages.get(player, "tasks.menu.lifecycle.item.line1", "state" to stateLabel(player, event.state)))
            add(messages.get(player, "tasks.menu.lifecycle.item.line2", "type" to runtimeLabel(player, event.runtime)))
            add(messages.get(player, "tasks.menu.lifecycle.item.line3", "time" to formatTime(event.timestampMillis)))

            event.durationMs?.let {
                add(messages.get(player, "tasks.menu.lifecycle.item.line4", "value" to "${it}ms"))
            }

            event.reason?.takeIf { it.isNotBlank() }?.let {
                add(messages.get(player, "tasks.menu.lifecycle.item.line5", "reason" to it))
            }
        }

        return createCard(
            materialFor(event.state),
            messages.get(player, "tasks.menu.lifecycle.item.name", "rank" to index, "value" to prettyName),
            lore
        )
    }

    private fun createEmptyItem(player: Player): ItemStack {
        return createCard(
            Material.BARRIER,
            messages.get(player, "tasks.menu.lifecycle.empty.name"),
            messages.getList(player, "tasks.menu.lifecycle.empty.lore")
        )
    }

    private fun createCard(material: Material, name: String, lore: List<String>): ItemStack {
        return ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(name)
            meta.lore = lore
            meta.addEnchant(org.bukkit.enchantments.Enchantment.UNBREAKING, 1, true)
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS)
            itemMeta = meta
        }
    }

    private fun materialFor(state: TaskLifecycleState): Material {
        return when (state) {
            TaskLifecycleState.ACTIVE -> Material.LIME_DYE
            TaskLifecycleState.FINISHED -> Material.GREEN_DYE
            TaskLifecycleState.CANCELLED -> Material.RED_DYE
            TaskLifecycleState.FAILED -> Material.BARRIER
        }
    }

    private fun stateLabel(player: Player, state: TaskLifecycleState): String {
        return messages.get(player, "tasks.menu.lifecycle.state.${state.name.lowercase()}")
    }

    private fun runtimeLabel(player: Player, runtime: TaskRuntimeType): String {
        return messages.get(player, "tasks.menu.lifecycle.runtime.${runtime.name.lowercase()}")
    }

    private fun formatTime(timestampMillis: Long): String {
        return Instant.ofEpochMilli(timestampMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalTime()
            .format(timeFormatter)
    }
}
