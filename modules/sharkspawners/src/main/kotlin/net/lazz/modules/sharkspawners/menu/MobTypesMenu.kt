package net.lazz.modules.sharkspawners.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.sharkspawners.service.SharkSpawnersService
import org.bukkit.Material
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

class MobTypesMenu(
    private val service: SharkSpawnersService
) {

    fun open(player: Player, moduleId: String, manager: ModuleService) {
        val coreMessages = CoreMessageResolver(manager.plugin)
        val controls = coreMessages.smartInventory(player)

        val menu = SmartInventory(
            holderName = "sharkspawners_mobs",
            title = service.getMessage(player.uniqueId, "mobs_menu.title"),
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

        menu.setItemsProvider { buildMobItems(player) }
        menu.setItemClickHandler { _, item, _ ->
            val tag = MenuItemTags.read(service.plugin, item) ?: return@setItemClickHandler
            if (tag.first != "mob") return@setItemClickHandler

            val type = runCatching { EntityType.valueOf(tag.second) }.getOrNull() ?: return@setItemClickHandler
            MobTypeMenu(service).open(player, moduleId, manager, type)
        }

        menu.setControlItem(SmartInventory.SlotType.LEFT_1, { buildAddMobItem(player) }) {
            player.closeInventory()
            player.sendMessage(
                service.getMessage(player.uniqueId, "mobs_menu.add.prompt")
            )

            service.requestInput(player) { actor, raw ->
                val type = service.parseMonsterType(raw)

                if (type == null) {
                    actor.sendMessage(
                        service.getMessage(actor.uniqueId, "mobs_menu.add.invalid")
                    )
                    MobTypesMenu(service).open(actor, moduleId, manager)
                    return@requestInput
                }

                val created = service.ensureMobEntry(type)

                actor.sendMessage(
                    service.getMessage(
                        actor.uniqueId,
                        if (created) "mobs_menu.add.created" else "mobs_menu.add.opened",
                        "mob" to service.formatEntityType(actor.uniqueId, type)
                    )
                )

                MobTypeMenu(service).open(actor, moduleId, manager, type)
            }
        }

        menu.open()
    }

    private fun buildMobItems(player: Player): List<ItemStack> {
        val types = service.getSupportedMonsterTypes()

        if (types.isEmpty()) {
            return listOf(
                item(
                    material = Material.BARRIER,
                    name = service.getMessage(player.uniqueId, "mobs_menu.none.name"),
                    lore = service.getMessageList(player.uniqueId, "mobs_menu.none.lore")
                )
            )
        }

        return types.map { type ->
            val percentage = service.getMobPercentage(type)
            val enabled = percentage > 0
            val material = materialFor(type)

            tag(
                item = item(
                    material = material,
                    name = service.getMessage(
                        player.uniqueId,
                        "mobs_menu.item.name",
                        "mob" to service.formatEntityType(player.uniqueId, type)
                    ),
                    lore = service.getMessageList(
                        player.uniqueId,
                        "mobs_menu.item.lore",
                        "mob" to service.formatEntityType(player.uniqueId, type),
                        "percentage" to "$percentage%",
                        "state" to service.getMessage(
                            player.uniqueId,
                            if (enabled) "mobs_menu.state.enabled" else "mobs_menu.state.disabled"
                        )
                    )
                ),
                action = "mob",
                value = type.name
            )
        }
    }

    private fun buildAddMobItem(player: Player): ItemStack {
        return item(
            material = Material.SPAWNER,
            name = service.getMessage(player.uniqueId, "mobs_menu.add.name"),
            lore = service.getMessageList(player.uniqueId, "mobs_menu.add.lore")
        )
    }

    private fun materialFor(type: EntityType): Material {
        return Material.matchMaterial("${type.name}_SPAWN_EGG") ?: Material.SPAWNER
    }

    private fun tag(item: ItemStack, action: String, value: String): ItemStack {
        return MenuItemTags.tag(service.plugin, item, action, value)
    }

    private fun item(material: Material, name: String, lore: List<String>): ItemStack {
        return SmartInventory.createItem(material, name, lore)
    }
}
