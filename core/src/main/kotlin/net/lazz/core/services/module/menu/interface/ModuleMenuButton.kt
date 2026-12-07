package net.lazz.core.services.module.menu.`interface`

import net.lazz.core.services.module.ModuleService
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack

interface ModuleMenuButton {

    fun slot(): Int

    fun item(player: Player, moduleId: String, manager: ModuleService): ItemStack

    fun click(player: Player, moduleId: String, manager: ModuleService, click: ClickType)
}