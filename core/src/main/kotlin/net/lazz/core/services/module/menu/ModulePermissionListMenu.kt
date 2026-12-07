package net.lazz.core.services.module.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModulePermissions
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.smartiventory.SmartInventory
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

class ModulePermissionListMenu(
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
            holderName = "module_permission_list",
            title = messages.get(player, "module.permission_list.title", "module" to id),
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
            val permissions = manager.getPermissions(id).sorted()

            when {
                !isLoaded -> listOf(
                    infoItem(
                        Material.BARRIER,
                        messages.get(player, "module.permission_list.not_loaded.name"),
                        listOf(
                            messages.get(player, "module.permission_list.not_loaded.line1"),
                            messages.get(player, "module.permission_list.not_loaded.line2")
                        )
                    )
                )

                permissions.isEmpty() -> listOf(
                    infoItem(
                        Material.BARRIER,
                        messages.get(player, "module.permission_list.empty.name"),
                        listOf(messages.get(player, "module.permission_list.empty.line"))
                    )
                )

                else -> permissions.map { permission ->
                    createPermissionItem(player, permission, isEnabled)
                }
            }
        }

        menu.open()
    }

    private fun createPermissionItem(
        player: Player,
        permission: String,
        isEnabled: Boolean
    ): ItemStack {
        val lore = mutableListOf<String>()

        if (!isEnabled) {
            lore.add(messages.get(player, "module.permission_list.shared.disabled_hint"))
            lore.add("")
        }

        lore.add(messages.get(player, "module.permission_list.item.line", "permission" to permission))

        return infoItem(
            Material.TRIPWIRE_HOOK,
            messages.get(player, "module.permission_list.item.name"),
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
