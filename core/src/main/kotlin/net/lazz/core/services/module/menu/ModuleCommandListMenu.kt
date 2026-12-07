package net.lazz.core.services.module.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModulePermissions
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.data.ModuleCommandInfo
import net.lazz.core.services.smartiventory.SmartInventory
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

class ModuleCommandListMenu(
    private val manager: ModuleService
) {

    private val messages = CoreMessageResolver(manager.plugin)

    fun open(player: Player, id: String) {
        if (!ModulePermissions.allows(player, ModulePermissions.INFO)) {
            player.sendMessage(
                messages.get(player, "module.shared.no_permission", "permission" to ModulePermissions.INFO)
            )
            return
        }

        val controls = messages.smartInventory(player)

        val menu = SmartInventory(
            holderName = "module_command_list",
            title = messages.get(player, "module.command_list.title", "module" to id),
            items = emptyList(),
            player = player,
            isPaginated = true,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "module:$id"),
            backMenuAction = { ModuleAdvancedInfoMenu(manager).open(player, id) },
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
            val isLoaded = manager.getContext(id) != null
            val isEnabled = manager.isEnabled(id)
            val commands = manager.getCommands(id).sortedBy { it.name.lowercase() }

            when {
                !isLoaded -> listOf(
                    infoItem(
                        Material.BARRIER,
                        messages.get(player, "module.command_list.not_loaded.name"),
                        listOf(
                            messages.get(player, "module.command_list.not_loaded.line1"),
                            messages.get(player, "module.command_list.not_loaded.line2")
                        )
                    )
                )

                commands.isEmpty() -> listOf(
                    infoItem(
                        Material.BARRIER,
                        messages.get(player, "module.command_list.empty.name"),
                        listOf(messages.get(player, "module.command_list.empty.line"))
                    )
                )

                else -> commands.map { createCommandItem(player, it, isEnabled) }
            }
        }

        menu.open()
    }

    private fun createCommandItem(
        player: Player,
        command: ModuleCommandInfo,
        isEnabled: Boolean
    ): ItemStack {
        val lore = mutableListOf<String>()

        if (!isEnabled) {
            lore.add(messages.get(player, "module.command_list.shared.disabled_hint"))
            lore.add("")
        }

        if (command.aliases.isNotEmpty()) {
            lore.add(messages.get(player, "module.command_list.item.aliases", "value" to command.aliases.joinToString(", ")))
        }

        command.permission?.let {
            lore.add(messages.get(player, "module.command_list.item.permission", "permission" to it))
        }

        if (command.subCommandPermissions.isNotEmpty()) {
            lore.add("")
            lore.add(messages.get(player, "module.command_list.item.sub_permissions"))
            command.subCommandPermissions.toSortedMap().forEach { (subCommand, permission) ->
                lore.add(
                    messages.get(
                        player,
                        "module.command_list.item.sub_permission",
                        "command" to command.name,
                        "subcommand" to subCommand,
                        "permission" to permission
                    )
                )
            }
        }

        if (command.cooldown > 0) {
            lore.add("")
            lore.add(
                messages.get(
                    player,
                    "module.command_list.item.cooldown",
                    "time" to String.format("%.1fs", command.cooldown / 1000.0)
                )
            )
        }

        command.cooldownBypassPermission?.let {
            lore.add(messages.get(player, "module.command_list.item.bypass", "permission" to it))
        }

        if (lore.isEmpty()) {
            lore.add(messages.get(player, "module.command_list.item.no_details"))
        }

        return infoItem(
            Material.COMMAND_BLOCK,
            messages.get(player, "module.command_list.item.name", "command" to command.name),
            lore
        )
    }

    private fun infoItem(mat: Material, name: String, lore: List<String>): ItemStack {
        return ItemStack(mat).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(name)
            meta.lore = lore
            itemMeta = meta
        }
    }
}
