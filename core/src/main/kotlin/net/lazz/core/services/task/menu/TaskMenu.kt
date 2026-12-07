package net.lazz.core.services.task.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.log.LogService
import net.lazz.core.services.log.LogMenu
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.core.services.smartiventory.SmartInventorySyncRegistry
import net.lazz.core.services.task.TaskService
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack

class TaskMenu(private val taskService: TaskService) {

    private val plugin = taskService.plugin
    private val logService: LogService get() = plugin.logService
    private val messages = CoreMessageResolver(plugin)

    fun open(player: Player) {
        val controls = messages.smartInventory(player)

        val menu = SmartInventory(
            holderName = "tasks_hub",
            title = messages.get(player, "tasks.menu.title"),
            items = emptyList(),
            player = player,
            rows = 6,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("tasks"),
            backMenuAction = { LogMenu(plugin.logService).open(player) },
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

        menu.setCustomItem(4, { createSummaryItem(player) })

        menu.setCustomItem(20, { createActionItem(player, Material.REDSTONE_TORCH, "tasks.menu.status_button.name", "tasks.menu.status_button.lore") }) {
            TaskStatusMenu(taskService).open(player)
        }

        menu.setCustomItem(22, { createActionItem(player, Material.LIME_DYE, "tasks.menu.sync_button.name", "tasks.menu.sync_button.lore") }) {
            TaskEntriesMenu(taskService, TaskEntriesMenu.EntryType.SYNC).open(player)
        }

        menu.setCustomItem(24, { createActionItem(player, Material.ORANGE_DYE, "tasks.menu.async_button.name", "tasks.menu.async_button.lore") }) {
            TaskEntriesMenu(taskService, TaskEntriesMenu.EntryType.ASYNC).open(player)
        }

        menu.setCustomItem(29, { createActionItem(player, Material.NETHER_STAR, "tasks.menu.top_button.name", "tasks.menu.top_button.lore") }) { event ->
            when {
                event.isRightClick -> TaskLifecycleMenu(taskService).open(player)
                event.isLeftClick -> TaskEntriesMenu(taskService, TaskEntriesMenu.EntryType.TOP).open(player)
            }
        }

        menu.setCustomItem(31, { createLogControlItem(player) }) { event ->
            when {
                event.isLeftClick -> {
                    logService.toggleDebug("TaskService")
                    SmartInventorySyncRegistry.refresh(plugin, "tasks")
                }

                event.isRightClick -> {
                    logService.toggleVerbose("TaskService")
                    SmartInventorySyncRegistry.refresh(plugin, "tasks")
                }
            }
        }

        menu.setCustomItem(33, { createActionItem(player, Material.CLOCK, "tasks.menu.system_button.name", "tasks.menu.system_button.lore") }) {
            TaskEntriesMenu(taskService, TaskEntriesMenu.EntryType.SYSTEM).open(player)
        }

        menu.open()
    }

    private fun createSummaryItem(player: Player): ItemStack {
        return createCard(
            Material.BOOK,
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

    private fun createLogControlItem(player: Player): ItemStack {
        val channel = logService.getChannel("TaskService")
        return createCard(
            Material.REDSTONE_TORCH,
            messages.get(player, "tasks.menu.verbose_debug_button.name"),
            messages.getList(
                player,
                "tasks.menu.verbose_debug_button.lore",
                "verbose_state" to stateLabel(player, channel.verbose),
                "debug_state" to stateLabel(player, channel.debug)
            )
        )
    }

    private fun createActionItem(
        player: Player,
        material: Material,
        nameKey: String,
        loreKey: String
    ): ItemStack {
        return createCard(
            material,
            messages.get(player, nameKey),
            messages.getList(player, loreKey)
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

    private fun stateLabel(player: Player, enabled: Boolean): String {
        return messages.get(
            player,
            if (enabled) "tasks.menu.toggle.on" else "tasks.menu.toggle.off"
        )
    }
}
