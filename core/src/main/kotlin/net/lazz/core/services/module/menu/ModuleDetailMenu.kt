package net.lazz.core.services.module.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModulePermissions
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.menu.registry.ModuleMenuButtonRegistry
import net.lazz.core.services.smartiventory.SmartInventory
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack

class ModuleDetailMenu(
    private val manager: ModuleService
) {

    private val messages = CoreMessageResolver(manager.plugin)

    fun open(player: Player, id: String) {
        if (manager.getDescription(id) == null) {
            player.sendMessage(messages.get(player, "module.command.info.not_found", "module" to id))
            return
        }

        val controls = messages.smartInventory(player)

        val menu = SmartInventory(
            holderName = "module_detail",
            title = messages.get(player, "module.detail.title", "module" to id),
            items = emptyList(),
            player = player,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "module:$id"),
            backMenuAction = { ModuleMenu(manager.plugin).open(player) },
            rows = 4,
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

        fun buildInfoItem(): ItemStack {
            if (!ModulePermissions.allows(player, ModulePermissions.INFO)) {
                return createLockedItem(player, ModulePermissions.INFO)
            }

            val desc = manager.getDescription(id)

            if (desc == null) {
                return createItem(
                    Material.BARRIER,
                    messages.get(player, "module.detail.info.name"),
                    listOf(messages.get(player, "module.command.info.not_found", "module" to id))
                )
            }

            return createItem(
                Material.BOOK,
                messages.get(player, "module.detail.info.name"),
                mutableListOf(
                    messages.get(player, "module.detail.info.id", "value" to desc.id),
                    messages.get(player, "module.detail.info.name_line", "value" to desc.name),
                    messages.get(player, "module.detail.info.version", "value" to desc.version),
                    "",
                    messages.get(player, "module.detail.info.description"),
                    "",
                    messages.get(player, "module.detail.info.click"),
                    messages.get(player, "module.detail.info.hint")
                )
            )
        }

        menu.setCustomItem(11, buildInfoItem()) {
            if (!ModulePermissions.allows(player, ModulePermissions.INFO)) {
                player.sendMessage(
                    messages.get(
                        player,
                        "module.shared.no_permission",
                        "permission" to ModulePermissions.INFO
                    )
                )
                return@setCustomItem
            }

            ModuleAdvancedInfoMenu(manager).open(player, id)
        }

        fun buildToggleItem(): ItemStack {
            val isEnabled = manager.isEnabled(id)
            val isLoading = manager.isLoading(id)
            val dependents = manager.getDependents(id)
            val actionPermission = if (isEnabled) ModulePermissions.DISABLE else ModulePermissions.ENABLE

            if (!ModulePermissions.allows(player, actionPermission)) {
                return createLockedItem(player, actionPermission)
            }

            val lore = mutableListOf<String>()

            if (isLoading) {
                lore.add(messages.get(player, "module.detail.loading.lore"))
            } else {
                lore.add(messages.get(player, "module.detail.confirm"))

                if (dependents.isNotEmpty()) {
                    lore.add("")
                    lore.add(messages.get(player, "module.detail.toggle.affected_title"))
                    dependents.forEach { dependent ->
                        lore.add(messages.get(player, "module.detail.toggle.affected_line", "module" to dependent))
                    }
                }
            }

            return createItem(
                mat = when {
                    isLoading -> Material.GRAY_DYE
                    isEnabled -> Material.REDSTONE_BLOCK
                    else -> Material.EMERALD_BLOCK
                },
                name = when {
                    isLoading -> messages.get(player, "module.detail.loading.name")
                    isEnabled -> messages.get(player, "module.detail.toggle.disable")
                    else -> messages.get(player, "module.detail.toggle.enable")
                },
                lore = lore
            )
        }

        fun buildReloadItem(): ItemStack {
            val isLoading = manager.isLoading(id)
            val dependents = manager.getDependents(id)

            if (!ModulePermissions.allows(player, ModulePermissions.RELOAD)) {
                return createLockedItem(player, ModulePermissions.RELOAD)
            }

            val lore = mutableListOf<String>()

            if (isLoading) {
                lore.add(messages.get(player, "module.detail.loading.lore"))
            } else {
                lore.add(messages.get(player, "module.detail.confirm"))

                if (dependents.isNotEmpty()) {
                    lore.add("")
                    lore.add(messages.get(player, "module.detail.reload.affected_title"))
                    dependents.forEach { dependent ->
                        lore.add(messages.get(player, "module.detail.reload.affected_line", "module" to dependent))
                    }
                }
            }

            return createItem(
                mat = if (isLoading) Material.GRAY_DYE else Material.BLAZE_POWDER,
                name = if (isLoading) {
                    messages.get(player, "module.detail.loading.name")
                } else {
                    messages.get(player, "module.detail.reload.name")
                },
                lore = lore
            )
        }

        fun loadingItem(): ItemStack {
            return createItem(
                Material.CLOCK,
                messages.get(player, "module.detail.loading.name"),
                listOf(messages.get(player, "module.detail.loading.lore"))
            )
        }

        menu.setCustomItem(14, buildToggleItem()) { click ->
            if (manager.isLoading(id)) return@setCustomItem

            val actionPermission = if (manager.isEnabled(id)) ModulePermissions.DISABLE else ModulePermissions.ENABLE
            if (!ModulePermissions.allows(player, actionPermission)) {
                player.sendMessage(
                    messages.get(
                        player,
                        "module.shared.no_permission",
                        "permission" to actionPermission
                    )
                )
                return@setCustomItem
            }

            if (click.click != ClickType.SHIFT_LEFT && click.click != ClickType.SHIFT_RIGHT) {
                player.sendMessage(messages.get(player, "module.detail.confirm_message"))
                return@setCustomItem
            }

            val future = if (manager.isEnabled(id)) {
                manager.disableCheckedAsync(id)
            } else {
                manager.enableCheckedAsync(id)
            }

            menu.updateItem(14, loadingItem())
            menu.updateItem(15, loadingItem())

            future.whenComplete { result, ex ->
                manager.plugin.server.scheduler.runTask(manager.plugin, Runnable {
                    if (ex != null || result == null) {
                        player.sendMessage(
                            messages.get(
                                player,
                                "module.detail.action_error",
                                "module" to id,
                                "reason" to (ex?.message ?: "empty result")
                            )
                        )
                    } else {
                        player.sendMessage(messages.resolve(player, result))
                    }

                    manager.plugin.server.scheduler.runTaskLater(manager.plugin, Runnable {
                        menu.updateItem(14, buildToggleItem())
                        menu.updateItem(15, buildReloadItem())
                    }, 10L)
                })
            }
        }

        menu.setCustomItem(15, buildReloadItem()) { click ->
            if (manager.isLoading(id)) return@setCustomItem

            if (!ModulePermissions.allows(player, ModulePermissions.RELOAD)) {
                player.sendMessage(
                    messages.get(
                        player,
                        "module.shared.no_permission",
                        "permission" to ModulePermissions.RELOAD
                    )
                )
                return@setCustomItem
            }

            if (click.click != ClickType.SHIFT_LEFT && click.click != ClickType.SHIFT_RIGHT) {
                player.sendMessage(messages.get(player, "module.detail.confirm_message"))
                return@setCustomItem
            }

            val future = manager.reloadCheckedAsync(id)

            menu.updateItem(14, loadingItem())
            menu.updateItem(15, loadingItem())

            future.whenComplete { result, ex ->
                manager.plugin.server.scheduler.runTask(manager.plugin, Runnable {
                    if (ex != null || result == null) {
                        player.sendMessage(
                            messages.get(
                                player,
                                "module.detail.action_error",
                                "module" to id,
                                "reason" to (ex?.message ?: "empty result")
                            )
                        )
                    } else {
                        player.sendMessage(messages.resolve(player, result))
                    }

                    manager.plugin.server.scheduler.runTaskLater(manager.plugin, Runnable {
                        menu.updateItem(14, buildToggleItem())
                        menu.updateItem(15, buildReloadItem())
                    }, 10L)
                })
            }
        }

        fun buildDiagnosticsItem(): ItemStack {
            if (!ModulePermissions.allows(player, ModulePermissions.INFO)) {
                return createLockedItem(player, ModulePermissions.INFO)
            }

            val snapshot = manager.lifecycleSnapshot(id)
            val services = manager.getServices(id)
            val lastReload = manager.lastReload(id)
            val dependents = manager.getDependents(id)

            val lore = mutableListOf(
                "§7State: §f${snapshot?.state ?: "UNKNOWN"}",
                "§7Generation: §f${snapshot?.generation ?: 0}",
                "§7Services: §f${services.size}",
                "§7Dependents: §f${if (dependents.isEmpty()) "none" else dependents.joinToString(", ")}",
                "§7Last reload: §f${lastReload?.outcome ?: "never"}"
            )

            snapshot?.lastError?.let { lore.add("§cLast error: §7$it") }

            lore.add("")
            lore.add("§eClick: diagnose")
            lore.add("§eShift+Click: reload plan")

            return createItem(Material.COMPASS, "§bModule diagnostics", lore)
        }

        menu.setCustomItem(13, buildDiagnosticsItem()) { click ->
            if (!ModulePermissions.allows(player, ModulePermissions.INFO)) {
                player.sendMessage(
                    messages.get(
                        player,
                        "module.shared.no_permission",
                        "permission" to ModulePermissions.INFO
                    )
                )
                return@setCustomItem
            }

            val report = if (click.click == ClickType.SHIFT_LEFT || click.click == ClickType.SHIFT_RIGHT) {
                manager.reloadPlanReport(id)
            } else {
                manager.diagnose(id)
            }

            report.lineSequence()
                .filter { it.isNotBlank() }
                .forEach { player.sendMessage(it) }
        }

        val builtInSlots = setOf(11, 13, 14, 15)
        val reservedSlots = builtInSlots + menu.reservedSlots()
        val trackedButtonSlots = mutableSetOf<Int>()

        fun renderRegisteredButtons() {
            val buttonsBySlot = ModuleMenuButtonRegistry.get(id.lowercase())
                .mapNotNull { button ->
                    runCatching {
                        val slot = button.slot()
                        if (slot !in 0 until (menu.rows * 9) || slot in reservedSlots) {
                            return@runCatching null
                        }

                        slot to button
                    }.getOrNull()
                }
                .toMap()

            trackedButtonSlots += buttonsBySlot.keys

            trackedButtonSlots.forEach { slot ->
                val button = buttonsBySlot[slot]

                if (button == null) {
                    menu.setCustomItem(slot, ItemStack(Material.AIR), null)
                    return@forEach
                }

                val item = runCatching { button.item(player, id, manager) }.getOrNull()
                    ?: ItemStack(Material.AIR)

                menu.setCustomItem(slot, item) { click ->
                    runCatching {
                        button.click(player, id, manager, click.click)
                    }
                }
            }
        }

        fun renderMenu() {
            menu.updateItem(11, buildInfoItem())
            menu.updateItem(13, buildDiagnosticsItem())
            menu.updateItem(14, buildToggleItem())
            menu.updateItem(15, buildReloadItem())
            renderRegisteredButtons()
        }

        renderMenu()

        menu.open()
    }

    private fun createItem(mat: Material, name: String, lore: List<String>): ItemStack {
        return ItemStack(mat).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(name)
            meta.lore = lore
            itemMeta = meta
        }
    }

    private fun createLockedItem(player: Player, permission: String): ItemStack {
        return ItemStack(Material.RED_WOOL).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(messages.get(player, "module.shared.locked.name"))
            meta.lore = messages.getList(
                player,
                "module.shared.locked.lore",
                "permission" to permission
            )
            itemMeta = meta
        }
    }
}
