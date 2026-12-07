package net.lazz.modules.sharkspawners.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.sharkspawners.service.SharkSpawnersService
import org.bukkit.Material
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

class MobTypeMenu(
    private val service: SharkSpawnersService
) {

    companion object {
        private const val SLOT_INFO = 13
    }

    fun open(player: Player, moduleId: String, manager: ModuleService, type: EntityType) {
        val coreMessages = CoreMessageResolver(manager.plugin)
        val controls = coreMessages.smartInventory(player)

        val menu = SmartInventory(
            holderName = "sharkspawners_mob_detail_${type.name.lowercase()}",
            title = service.getMessage(
                player.uniqueId,
                "mob_detail.title",
                "mob" to service.formatEntityType(player.uniqueId, type)
            ),
            items = emptyList(),
            player = player,
            rows = 4,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "module:$moduleId"),
            backMenuAction = { MobTypesMenu(service).open(player, moduleId, manager) },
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

        menu.setCustomItem(SLOT_INFO, { buildInfoItem(player, type) })

        menu.setControlItem(SmartInventory.SlotType.LEFT_2, { buildAdjustItem(player, type, -10, Material.REDSTONE_BLOCK) }) {
            adjust(player, type, -10)
        }

        menu.setControlItem(SmartInventory.SlotType.LEFT_1, { buildAdjustItem(player, type, -1, Material.REDSTONE_TORCH) }) {
            adjust(player, type, -1)
        }

        menu.setControlItem(SmartInventory.SlotType.RIGHT_1, { buildAdjustItem(player, type, 1, Material.LAPIS_LAZULI) }) {
            adjust(player, type, 1)
        }

        menu.setControlItem(SmartInventory.SlotType.RIGHT_2, { buildAdjustItem(player, type, 10, Material.EMERALD) }) {
            adjust(player, type, 10)
        }

        menu.open()
    }

    private fun adjust(player: Player, type: EntityType, delta: Int) {
        service.adjustMobPercentage(type, delta)
    }

    private fun buildInfoItem(player: Player, type: EntityType): ItemStack {
        val percentage = service.getMobPercentage(type)
        val mode = service.getMessage(
            player.uniqueId,
            if (service.getRemovalMode() == SharkSpawnersService.RemovalMode.GLOBAL) {
                "mob_detail.mode.global"
            } else {
                "mob_detail.mode.per_mob"
            }
        )

        return item(
            material = Material.SPAWNER,
            name = service.getMessage(
                player.uniqueId,
                "mob_detail.info.name",
                "mob" to service.formatEntityType(player.uniqueId, type)
            ),
            lore = service.getMessageList(
                player.uniqueId,
                "mob_detail.info.lore",
                "mob" to service.formatEntityType(player.uniqueId, type),
                "percentage" to "$percentage%",
                "mode" to mode,
                "global" to "${service.getGlobalPercentage()}%"
            )
        )
    }

    private fun buildAdjustItem(
        player: Player,
        type: EntityType,
        delta: Int,
        material: Material
    ): ItemStack {
        val percentage = service.getMobPercentage(type)
        val step = kotlin.math.abs(delta)

        return item(
            material = material,
            name = service.getMessage(
                player.uniqueId,
                when (delta) {
                    -10 -> "mob_detail.adjust.minus10.name"
                    -1 -> "mob_detail.adjust.minus1.name"
                    1 -> "mob_detail.adjust.plus1.name"
                    else -> "mob_detail.adjust.plus10.name"
                },
                "mob" to service.formatEntityType(player.uniqueId, type),
                "percentage" to "$percentage%",
                "step" to step
            ),
            lore = service.getMessageList(
                player.uniqueId,
                "mob_detail.adjust.lore",
                "mob" to service.formatEntityType(player.uniqueId, type),
                "percentage" to "$percentage%",
                "step" to step
            )
        )
    }

    private fun item(material: Material, name: String, lore: List<String>): ItemStack {
        return SmartInventory.createItem(material, name, lore)
    }
}
