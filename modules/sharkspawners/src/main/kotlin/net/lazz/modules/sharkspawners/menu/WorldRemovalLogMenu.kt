package net.lazz.modules.sharkspawners.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.sharkspawners.model.RemovalLogEntry
import net.lazz.modules.sharkspawners.service.SharkSpawnersService
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

class WorldRemovalLogMenu(
    private val service: SharkSpawnersService
) {

    fun open(player: Player, moduleId: String, manager: ModuleService, worldName: String) {
        val coreMessages = CoreMessageResolver(manager.plugin)
        val controls = coreMessages.smartInventory(player)

        val menu = SmartInventory(
            holderName = "sharkspawners_world_log_${worldName.lowercase()}",
            title = service.getMessage(
                player.uniqueId,
                "world_log_menu.title",
                "world" to worldName
            ),
            items = emptyList(),
            player = player,
            rows = 6,
            isPaginated = true,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "module:$moduleId"),
            backMenuAction = { WorldsMenu(service).open(player, moduleId, manager) },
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

        menu.setItemsProvider { buildLogItems(player, worldName) }
        menu.setItemClickHandler { _, item, _ ->
            val tag = MenuItemTags.read(service.plugin, item) ?: return@setItemClickHandler
            if (tag.first != "removal_log") return@setItemClickHandler

            val target = decodeTeleportTarget(tag.second) ?: return@setItemClickHandler
            val world = Bukkit.getWorld(target.worldName)

            if (world == null) {
                player.sendMessage(
                    service.getMessage(player.uniqueId, "world_log_menu.messages.world_unavailable", "world" to target.worldName)
                )
                return@setItemClickHandler
            }

            player.closeInventory()

            val location = Location(
                world,
                target.blockX + 0.5,
                target.blockY + 1.0,
                target.blockZ + 0.5,
                player.location.yaw,
                player.location.pitch
            )

            if (player.teleport(location)) {
                player.sendMessage(
                    service.getMessage(
                        player.uniqueId,
                        "world_log_menu.messages.teleported",
                        "world" to target.worldName,
                        "x" to target.blockX,
                        "y" to target.blockY,
                        "z" to target.blockZ
                    )
                )
            } else {
                player.sendMessage(
                    service.getMessage(
                        player.uniqueId,
                        "world_log_menu.messages.teleport_failed",
                        "world" to target.worldName
                    )
                )
            }
        }
        menu.setControlItem(SmartInventory.SlotType.LEFT_1, { buildToggleItem(player, worldName) }) {
            val enabled = if (service.isWorldEnabled(worldName)) {
                service.disableWorld(worldName)
            } else {
                service.enableWorld(worldName)
            }

            player.sendMessage(
                service.getMessage(
                    player.uniqueId,
                    if (enabled) "world_log_menu.messages.enabled" else "world_log_menu.messages.disabled",
                    "world" to worldName
                )
            )
        }
        menu.open()
    }

    private fun buildLogItems(player: Player, worldName: String): List<ItemStack> {
        val entries = service.getRemovalLogEntries(worldName)

        if (entries.isEmpty()) {
            return listOf(
                item(
                    material = Material.BARRIER,
                    name = service.getMessage(player.uniqueId, "world_log_menu.none.name"),
                    lore = service.getMessageList(player.uniqueId, "world_log_menu.none.lore")
                )
            )
        }

        return entries.map { entry ->
            val type = service.parseMonsterType(entry.mobType)
            val mobName = if (type != null) {
                service.formatEntityType(player.uniqueId, type)
            } else {
                entry.mobType
            }

            tag(
                item = item(
                    material = materialFor(type),
                    name = service.getMessage(
                        player.uniqueId,
                        "world_log_menu.item.name",
                        "mob" to mobName
                    ),
                    lore = service.getMessageList(
                        player.uniqueId,
                        "world_log_menu.item.lore",
                        "world" to entry.worldName,
                        "mob" to mobName,
                        "chunk_x" to entry.chunkX,
                        "chunk_z" to entry.chunkZ,
                        "block_x" to entry.blockX,
                        "block_y" to entry.blockY,
                        "block_z" to entry.blockZ,
                        "time" to service.formatRemovalTimestamp(entry.timestamp)
                    )
                ),
                action = "removal_log",
                value = encodeTeleportTarget(entry)
            )
        }
    }

    private fun buildToggleItem(player: Player, worldName: String): ItemStack {
        val enabled = service.isWorldEnabled(worldName)
        val stateKey = if (enabled) "world_log_menu.state.enabled" else "world_log_menu.state.disabled"
        val nameKey = if (enabled) "world_log_menu.toggle.name.enabled" else "world_log_menu.toggle.name.disabled"
        val loreKey = if (enabled) "world_log_menu.toggle.lore.enabled" else "world_log_menu.toggle.lore.disabled"

        return item(
            material = if (enabled) Material.RED_DYE else Material.LIME_DYE,
            name = service.getMessage(
                player.uniqueId,
                nameKey,
                "world" to worldName
            ),
            lore = service.getMessageList(
                player.uniqueId,
                loreKey,
                "world" to worldName,
                "state" to service.getMessage(player.uniqueId, stateKey)
            )
        )
    }

    private fun encodeTeleportTarget(entry: RemovalLogEntry): String {
        return listOf(
            entry.worldName,
            entry.chunkX.toString(),
            entry.chunkZ.toString(),
            entry.blockX.toString(),
            entry.blockY.toString(),
            entry.blockZ.toString(),
            entry.timestamp.toString(),
            entry.mobType
        ).joinToString("|")
    }

    private fun decodeTeleportTarget(value: String): TeleportTarget? {
        val parts = value.split('|')
        if (parts.size < 6) return null

        return runCatching {
            TeleportTarget(
                worldName = parts[0],
                chunkX = parts.getOrNull(1)?.toInt() ?: 0,
                chunkZ = parts.getOrNull(2)?.toInt() ?: 0,
                blockX = parts[3].toInt(),
                blockY = parts[4].toInt(),
                blockZ = parts[5].toInt()
            )
            }.getOrNull()
    }

    private data class TeleportTarget(
        val worldName: String,
        val chunkX: Int,
        val chunkZ: Int,
        val blockX: Int,
        val blockY: Int,
        val blockZ: Int
    )

    private fun materialFor(type: EntityType?): Material {
        if (type == null) {
            return Material.SPAWNER
        }

        return Material.matchMaterial("${type.name}_SPAWN_EGG") ?: Material.SPAWNER
    }

    private fun tag(item: ItemStack, action: String, value: String): ItemStack {
        return MenuItemTags.tag(service.plugin, item, action, value)
    }

    private fun item(material: Material, name: String, lore: List<String>): ItemStack {
        return SmartInventory.createItem(material, name, lore)
    }
}
