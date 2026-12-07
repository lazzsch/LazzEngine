package net.lazz.core.services.task.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.core.services.task.TaskService
import net.lazz.core.services.smartiventory.SmartInventorySyncRegistry
import org.bukkit.entity.Player
import org.bukkit.Material
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack

class TaskEntriesMenu(
    private val taskService: TaskService,
    private val type: EntryType
) {

    enum class EntryType {
        SYNC,
        ASYNC,
        SYSTEM,
        TOP
    }

    private val plugin = taskService.plugin
    private val messages = CoreMessageResolver(plugin)
    private var currentEntries: List<String> = emptyList()

    private val entrySlots = listOf(10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34)

    fun open(player: Player) {
        val controls = messages.smartInventory(player)
        val menuKey = when (type) {
            EntryType.SYNC -> "tasks.menu.entries.sync.title"
            EntryType.ASYNC -> "tasks.menu.entries.async.title"
            EntryType.SYSTEM -> "tasks.menu.entries.system.title"
            EntryType.TOP -> "tasks.menu.entries.top.title"
        }

        val menu = SmartInventory(
            holderName = "tasks_${type.name.lowercase()}",
            title = messages.get(player, menuKey),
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
        menu.setItemClickHandler { event, _, slot ->
            if (!event.isShiftClick || type == EntryType.TOP) {
                return@setItemClickHandler
            }

            val index = entrySlots.indexOf(slot)
            if (index < 0) {
                return@setItemClickHandler
            }

            val taskIndex = menu.getCurrentPage() * entrySlots.size + index
            val taskName = currentEntries.getOrNull(taskIndex) ?: return@setItemClickHandler

            taskService.cancel(taskName)
            player.sendMessage(
                messages.get(
                    player,
                    "tasks.menu.entries.cancelled",
                    "value" to taskName.replace('_', ' ')
                )
            )
            SmartInventorySyncRegistry.refresh(plugin, "tasks")
        }

        menu.open()
    }

    private fun buildEntries(player: Player): List<ItemStack> {
        return when (type) {
            EntryType.SYNC -> taskService.getSyncTasks()
                .sorted()
                .also { currentEntries = it }
                .mapIndexed { index, name -> createTaskItem(player, index + 1, name, Material.LIME_DYE, "tasks.menu.entries.sync", true) }
                .ifEmpty { listOf(createEmptyItem(player, "tasks.menu.entries.sync")) }

            EntryType.ASYNC -> taskService.getAsyncTasks()
                .sorted()
                .also { currentEntries = it }
                .mapIndexed { index, name -> createTaskItem(player, index + 1, name, Material.ORANGE_DYE, "tasks.menu.entries.async", true) }
                .ifEmpty { listOf(createEmptyItem(player, "tasks.menu.entries.async")) }

            EntryType.SYSTEM -> taskService.getTaskSystems()
                .sorted()
                .also { currentEntries = it }
                .mapIndexed { index, name -> createTaskItem(player, index + 1, name, Material.CLOCK, "tasks.menu.entries.system", true) }
                .ifEmpty { listOf(createEmptyItem(player, "tasks.menu.entries.system")) }

            EntryType.TOP -> taskService.getTopTasks()
                .also { currentEntries = emptyList() }
                .mapIndexed { index, line -> createTopItem(player, index + 1, line) }
                .ifEmpty { listOf(createEmptyItem(player, "tasks.menu.entries.top")) }
        }
    }

    private fun createTaskItem(
        player: Player,
        index: Int,
        name: String,
        material: Material,
        messageBase: String,
        cancellable: Boolean
    ): ItemStack {
        val prettyName = name.replace('_', ' ')
        val lore = buildList {
            add(messages.get(player, "$messageBase.line1", "value" to prettyName))
            add(messages.get(player, "$messageBase.line2", "index" to index))
            if (cancellable) {
                add("")
                add(messages.get(player, "tasks.menu.entries.cancel_hint"))
            }
            add("")
            add(messages.get(player, "$messageBase.hint"))
        }

        return createCard(
            material,
            messages.get(player, "$messageBase.name", "rank" to index, "value" to prettyName),
            lore
        )
    }

    private fun createTopItem(player: Player, index: Int, line: String): ItemStack {
        return createCard(
            Material.PAPER,
            messages.get(player, "tasks.menu.entries.top.item.name", "rank" to index),
            listOf(messages.get(player, "tasks.menu.entries.top.item.line", "value" to line))
        )
    }

    private fun createEmptyItem(player: Player, base: String): ItemStack {
        return createCard(
            Material.BARRIER,
            messages.get(player, "$base.empty.name"),
            messages.getList(player, "$base.empty.lore")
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
}
