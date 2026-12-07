package net.lazz.modules.sharkspawners

import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.menu.`interface`.ModuleMenuButton
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.sharkspawners.menu.ConfigOptionsMenu
import net.lazz.modules.sharkspawners.service.SharkSpawnersService
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack

class ConfigMenuButton(
    private val service: SharkSpawnersService
) : ModuleMenuButton {

    override fun slot(): Int = 12

    override fun item(player: Player, moduleId: String, manager: ModuleService): ItemStack {
        val debug = state(player, service.isDebugEnabled())
        val verbose = state(player, service.isVerboseEnabled())
        val mode = service.getMessage(
            player.uniqueId,
            if (service.getRemovalMode() == SharkSpawnersService.RemovalMode.GLOBAL) {
                "config_button.mode.global"
            } else {
                "config_button.mode.per_mob"
            }
        )

        return SmartInventory.createItem(
            material = Material.COMPARATOR,
            name = service.getMessage(player.uniqueId, "config_button.name"),
            lore = service.getMessageList(
                player.uniqueId,
                "config_button.lore",
                "debug" to debug,
                "verbose" to verbose,
                "mode" to mode,
                "global" to "${service.getGlobalPercentage()}%",
                "area" to service.getRemovalChunkAreaLabel(),
                "removals" to service.getRemovalCountPerArea(),
                "worlds" to service.getConfiguredWorlds().size,
                "mobs" to service.getSupportedMonsterTypes().size
            )
        )
    }

    override fun click(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        click: ClickType
    ) {
        ConfigOptionsMenu(service).open(player, moduleId, manager)
    }

    private fun state(player: Player, enabled: Boolean): String {
        return service.getMessage(
            player.uniqueId,
            if (enabled) "config_button.state.enabled" else "config_button.state.disabled"
        )
    }
}
