package net.lazz.core.services.module.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModulePermissions
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.smartiventory.SmartInventory
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

class ModuleAdvancedInfoMenu(
    private val manager: ModuleService
) {

    private val messages = CoreMessageResolver(manager.plugin)

    fun open(player: Player, id: String) {
        if (manager.getDescription(id) == null) {
            player.sendMessage(messages.get(player, "module.command.info.not_found", "module" to id))
            return
        }

        if (!ModulePermissions.allows(player, ModulePermissions.INFO)) {
            player.sendMessage(
                messages.get(player, "module.shared.no_permission", "permission" to ModulePermissions.INFO)
            )
            return
        }

        val controls = messages.smartInventory(player)

        val menu = SmartInventory(
            holderName = "module_advanced_info",
            title = messages.get(player, "module.advanced.title", "module" to id),
            items = emptyList(),
            player = player,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "module:$id"),
            rows = 4,
            backMenuAction = { ModuleDetailMenu(manager).open(player, id) },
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

        fun buildDependenciesItem(): ItemStack {
            val desc = manager.getDescription(id)
            val dependencyLore = mutableListOf<String>()

            if (desc == null) {
                dependencyLore.add(messages.get(player, "module.command.info.not_found", "module" to id))
            } else if (
                desc.depends.isEmpty() &&
                desc.softDepends.isEmpty() &&
                desc.pluginDepends.isEmpty() &&
                desc.pluginSoftDepends.isEmpty()
            ) {
                dependencyLore.add(messages.get(player, "module.advanced.dependencies.none"))
            } else {
                if (desc.depends.isNotEmpty()) {
                    dependencyLore.add(messages.get(player, "module.advanced.dependencies.modules_required"))
                    desc.depends.forEach { moduleId ->
                        dependencyLore.add(dependencyLine(manager.isEnabled(moduleId), moduleId, hardFail = true))
                    }
                }

                if (desc.softDepends.isNotEmpty()) {
                    if (dependencyLore.isNotEmpty()) dependencyLore.add("")
                    dependencyLore.add(messages.get(player, "module.advanced.dependencies.modules_optional"))
                    desc.softDepends.forEach { moduleId ->
                        dependencyLore.add(dependencyLine(manager.isEnabled(moduleId), moduleId, hardFail = false))
                    }
                }

                if (desc.pluginDepends.isNotEmpty()) {
                    if (dependencyLore.isNotEmpty()) dependencyLore.add("")
                    dependencyLore.add(messages.get(player, "module.advanced.dependencies.plugins_required"))
                    desc.pluginDepends.forEach { pluginId ->
                        dependencyLore.add(
                            dependencyLine(
                                Bukkit.getPluginManager().isPluginEnabled(pluginId),
                                pluginId,
                                hardFail = true
                            )
                        )
                    }
                }

                if (desc.pluginSoftDepends.isNotEmpty()) {
                    if (dependencyLore.isNotEmpty()) dependencyLore.add("")
                    dependencyLore.add(messages.get(player, "module.advanced.dependencies.plugins_optional"))
                    desc.pluginSoftDepends.forEach { pluginId ->
                        dependencyLore.add(
                            dependencyLine(
                                Bukkit.getPluginManager().isPluginEnabled(pluginId),
                                pluginId,
                                hardFail = false
                            )
                        )
                    }
                }
            }

            return createItem(
                Material.CHEST,
                messages.get(player, "module.advanced.dependencies.name"),
                dependencyLore
            )
        }

        fun buildDependentsItem(): ItemStack {
            val dependentLore = mutableListOf<String>()
            val dependents = manager.getDependents(id)

            if (dependents.isEmpty()) {
                dependentLore.add(messages.get(player, "module.advanced.dependents.none"))
            } else {
                dependents.forEach { dependent ->
                    dependentLore.add(messages.get(player, "module.advanced.dependents.line", "module" to dependent))
                }
            }

            return createItem(
                Material.HOPPER,
                messages.get(player, "module.advanced.dependents.name"),
                dependentLore
            )
        }

        fun buildCommandsItem(): ItemStack {
            val commandLore = mutableListOf<String>()
            val isLoaded = manager.getContext(id) != null
            val isEnabled = manager.isEnabled(id)
            val commands = manager.getCommands(id)

            if (!isLoaded) {
                commandLore.add(messages.get(player, "module.advanced.commands.not_loaded"))
                commandLore.add(messages.get(player, "module.advanced.commands.load_hint"))
            } else {
                if (!isEnabled) {
                    commandLore.add(messages.get(player, "module.advanced.commands.disabled_hint"))
                    commandLore.add("")
                }

                commandLore.add(messages.get(player, "module.advanced.commands.count", "count" to commands.size))

                if (commands.isEmpty()) {
                    commandLore.add(messages.get(player, "module.advanced.commands.none"))
                }
            }

            commandLore.add("")
            commandLore.add(messages.get(player, "module.advanced.commands.open"))

            return createItem(
                Material.COMMAND_BLOCK,
                messages.get(player, "module.advanced.commands.name"),
                commandLore
            )
        }

        menu.setCustomItem(14, buildCommandsItem()) {
            ModuleCommandListMenu(manager).open(player, id)
        }

        fun buildPermissionsItem(): ItemStack {
            val permissionLore = mutableListOf<String>()
            val isLoaded = manager.getContext(id) != null
            val isEnabled = manager.isEnabled(id)
            val permissions = manager.getPermissions(id)

            if (!isLoaded) {
                permissionLore.add(messages.get(player, "module.advanced.permissions.not_loaded"))
                permissionLore.add(messages.get(player, "module.advanced.permissions.load_hint"))
            } else {
                if (!isEnabled) {
                    permissionLore.add(messages.get(player, "module.advanced.permissions.disabled_hint"))
                    permissionLore.add("")
                }

                permissionLore.add(messages.get(player, "module.advanced.permissions.count", "count" to permissions.size))

                if (permissions.isEmpty()) {
                    permissionLore.add(messages.get(player, "module.advanced.permissions.none"))
                }
            }

            permissionLore.add("")
            permissionLore.add(messages.get(player, "module.advanced.permissions.open"))

            return createItem(
                Material.TRIPWIRE_HOOK,
                messages.get(player, "module.advanced.permissions.name"),
                permissionLore
            )
        }

        menu.setCustomItem(15, buildPermissionsItem()) {
            ModulePermissionListMenu(manager).open(player, id)
        }

        fun renderMenu() {
            menu.updateItem(11, buildDependenciesItem())
            menu.updateItem(12, buildDependentsItem())
            menu.updateItem(14, buildCommandsItem())
            menu.updateItem(15, buildPermissionsItem())
        }

        renderMenu()

        menu.open()
    }

    private fun dependencyLine(ok: Boolean, target: String, hardFail: Boolean): String {
        val color = when {
            ok -> "§a"
            hardFail -> "§c"
            else -> "§7"
        }

        return "§7- $color$target"
    }

    private fun createItem(mat: Material, name: String, lore: List<String>): ItemStack {
        return ItemStack(mat).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(name)
            meta.lore = lore
            itemMeta = meta
        }
    }
}
