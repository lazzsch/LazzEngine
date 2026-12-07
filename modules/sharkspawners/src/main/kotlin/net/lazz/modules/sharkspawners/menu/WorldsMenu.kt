package net.lazz.modules.sharkspawners.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.sharkspawners.service.SharkSpawnersService
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

class WorldsMenu(
    private val service: SharkSpawnersService
) {

    fun open(player: Player, moduleId: String, manager: ModuleService) {
        val coreMessages = CoreMessageResolver(manager.plugin)
        val controls = coreMessages.smartInventory(player)

        val menu = SmartInventory(
            holderName = "sharkspawners_worlds",
            title = service.getMessage(player.uniqueId, "worlds_menu.title"),
            items = emptyList(),
            player = player,
            rows = 6,
            isPaginated = true,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "module:$moduleId"),
            backMenuAction = { ConfigOptionsMenu(service).open(player, moduleId, manager) },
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

        menu.setItemsProvider { buildWorldItems(player) }
        menu.setItemClickHandler { event, item, _ ->
            val tag = MenuItemTags.read(service.plugin, item) ?: return@setItemClickHandler
            if (tag.first != "world") return@setItemClickHandler

            if (event.isShiftClick) {
                val removed = service.removeConfiguredWorld(tag.second)
                if (removed) {
                    player.sendMessage(
                        service.getMessage(
                            player.uniqueId,
                            "worlds_menu.messages.removed",
                            "world" to tag.second
                        )
                    )
                }
                return@setItemClickHandler
            }

            WorldRemovalLogMenu(service).open(player, moduleId, manager, tag.second)
        }

        menu.setControlItem(SmartInventory.SlotType.LEFT_1, { buildAddWorldItem(player) }) {
            player.closeInventory()
            player.sendMessage(
                service.getMessage(player.uniqueId, "worlds_menu.add.prompt")
            )

            service.requestInput(player) { actor, raw ->
                val worldName = raw.trim()

                if (worldName.isBlank()) {
                    actor.sendMessage(
                        service.getMessage(actor.uniqueId, "worlds_menu.add.invalid")
                    )
                    WorldsMenu(service).open(actor, moduleId, manager)
                    return@requestInput
                }

                val added = service.addConfiguredWorld(worldName)

                actor.sendMessage(
                    service.getMessage(
                        actor.uniqueId,
                        if (added) "worlds_menu.messages.added" else "worlds_menu.add.exists",
                        "world" to worldName
                    )
                )

                WorldsMenu(service).open(actor, moduleId, manager)
            }
        }

        menu.open()
    }

    private fun buildWorldItems(player: Player): List<ItemStack> {
        val worlds = service.getConfiguredWorlds().sortedBy { it.lowercase() }

        if (worlds.isEmpty()) {
            return listOf(
                item(
                    material = Material.BARRIER,
                    name = service.getMessage(player.uniqueId, "worlds_menu.none.name"),
                    lore = service.getMessageList(player.uniqueId, "worlds_menu.none.lore")
                )
            )
        }

        return worlds.map { worldName ->
            val loaded = Bukkit.getWorld(worldName) != null
            val enabled = service.isWorldEnabled(worldName)
            val material = if (loaded) Material.GRASS_BLOCK else Material.MAP
            val loreKey = if (loaded) "worlds_menu.item.lore.loaded" else "worlds_menu.item.lore.unloaded"

            tag(
                item = item(
                    material = material,
                    name = service.getMessage(
                        player.uniqueId,
                        "worlds_menu.item.name",
                        "world" to worldName
                    ),
                    lore = service.getMessageList(
                        player.uniqueId,
                        loreKey,
                        "state" to service.getMessage(
                            player.uniqueId,
                            if (loaded) "worlds_menu.state.loaded" else "worlds_menu.state.unloaded"
                        ),
                        "scan_state" to service.getMessage(
                            player.uniqueId,
                            if (enabled) "worlds_menu.scan.enabled" else "worlds_menu.scan.disabled"
                        )
                    )
                ),
                action = "world",
                value = worldName
            )
        }
    }

    private fun buildAddWorldItem(player: Player): ItemStack {
        return item(
            material = Material.ANVIL,
            name = service.getMessage(player.uniqueId, "worlds_menu.add.name"),
            lore = service.getMessageList(player.uniqueId, "worlds_menu.add.lore")
        )
    }

    private fun tag(item: ItemStack, action: String, value: String): ItemStack {
        return MenuItemTags.tag(service.plugin, item, action, value)
    }

    private fun item(material: Material, name: String, lore: List<String>): ItemStack {
        return SmartInventory.createItem(material, name, lore)
    }
}
