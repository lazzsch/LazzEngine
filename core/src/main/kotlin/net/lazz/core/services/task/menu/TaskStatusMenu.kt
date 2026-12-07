package net.lazz.core.services.task.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.core.services.task.TaskService
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack

class TaskStatusMenu(private val taskService: TaskService) {

    private val plugin = taskService.plugin
    private val messages = CoreMessageResolver(plugin)

    fun open(player: Player) {
        val controls = messages.smartInventory(player)

        val menu = SmartInventory(
            holderName = "tasks_status",
            title = messages.get(player, "tasks.menu.status.title"),
            items = emptyList(),
            player = player,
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

        menu.setCustomItem(4, { createOverviewItem(player) })

        menu.setCustomItem(20, { createTpsItem(player) })
        menu.setCustomItem(22, { createStateItem(player) })
        menu.setCustomItem(24, { createQueueItem(player) })

        menu.setCustomItem(29, { createThreadsItem(player) })
        menu.setCustomItem(31, { createTotalItem(player) })
        menu.setCustomItem(33, { createLegendItem(player) })

        menu.open()
    }

    private fun createOverviewItem(player: Player): ItemStack {
        return createCard(
            Material.BEACON,
            messages.get(player, "tasks.menu.summary.name"),
            listOf(
                messages.get(player, "tasks.menu.summary.state", "value" to stateText(player)),
                messages.get(player, "tasks.menu.summary.tps", "value" to taskService.getColoredTPS()),
                messages.get(player, "tasks.menu.summary.total", "value" to taskService.getAllTasks().size),
                "",
                messages.get(player, "tasks.menu.summary.hint")
            )
        )
    }

    private fun createTpsItem(player: Player): ItemStack {
        return createCard(
            Material.CLOCK,
            messages.get(player, "tasks.menu.tps.name"),
            listOf(
                messages.get(player, "tasks.menu.tps.value", "value" to taskService.getColoredTPS()),
                messages.get(player, "tasks.menu.tps.state", "state" to stateText(player))
            )
        )
    }

    private fun createStateItem(player: Player): ItemStack {
        return createCard(
            Material.REDSTONE_TORCH,
            messages.get(player, "tasks.menu.state.name"),
            listOf(
                messages.get(player, "tasks.menu.state.value", "value" to stateText(player)),
                messages.get(player, "tasks.menu.state.load", "value" to taskService.getColoredTPS()),
                "",
                messages.get(player, "tasks.menu.state.legend")
            )
        )
    }

    private fun createQueueItem(player: Player): ItemStack {
        return createCard(
            Material.CHEST,
            messages.get(player, "tasks.menu.queue.name"),
            listOf(
                messages.get(player, "tasks.menu.queue.value", "value" to taskService.getQueueSize()),
                messages.get(player, "tasks.menu.queue.total", "value" to taskService.getAllTasks().size),
                "",
                messages.get(player, "tasks.menu.queue.hint")
            )
        )
    }

    private fun createThreadsItem(player: Player): ItemStack {
        return createCard(
            Material.COMPARATOR,
            messages.get(player, "tasks.menu.threads.name"),
            listOf(
                messages.get(player, "tasks.menu.threads.value", "value" to taskService.getActiveThreads()),
                messages.get(player, "tasks.menu.threads.hint")
            )
        )
    }

    private fun createTotalItem(player: Player): ItemStack {
        return createCard(
            Material.WRITABLE_BOOK,
            messages.get(player, "tasks.menu.total.name"),
            listOf(
                messages.get(player, "tasks.menu.total.value", "value" to taskService.getAllTasks().size),
                messages.get(player, "tasks.menu.total.hint")
            )
        )
    }

    private fun createLegendItem(player: Player): ItemStack {
        return createCard(
            Material.PAPER,
            messages.get(player, "tasks.menu.legend.name"),
            listOf(
                messages.get(player, "tasks.menu.legend.line1"),
                messages.get(player, "tasks.menu.legend.line2"),
                messages.get(player, "tasks.menu.legend.line3")
            )
        )
    }

    private fun createActivityItem(player: Player): ItemStack {
        return createCard(
            Material.CLOCK,
            messages.get(player, "tasks.menu.lifecycle_button.name"),
            messages.getList(player, "tasks.menu.lifecycle_button.lore")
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

    private fun stateText(player: Player): String {
        return messages.get(player, "tasks.menu.state.${taskService.getState().key}")
    }
}
