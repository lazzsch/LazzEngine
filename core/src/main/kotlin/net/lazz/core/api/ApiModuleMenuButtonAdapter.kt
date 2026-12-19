package net.lazz.core.api

import net.lazz.api.module.ModuleContext
import net.lazz.api.module.ModuleMenuButton
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack

/**
 * Bridges a public API [ModuleMenuButton] into the Core's internal module menu registry.
 * The module's public [ModuleContext] is forwarded to the callbacks so modules never need
 * Core implementation types.
 */
class ApiModuleMenuButtonAdapter(
    private val context: ModuleContext,
    private val button: ModuleMenuButton
) : net.lazz.core.services.module.menu.`interface`.ModuleMenuButton {

    override fun slot(): Int = button.slot()

    override fun item(
        player: Player,
        moduleId: String,
        manager: net.lazz.core.services.module.ModuleService
    ): ItemStack = button.item(player, moduleId, context)

    override fun click(
        player: Player,
        moduleId: String,
        manager: net.lazz.core.services.module.ModuleService,
        click: ClickType
    ) = button.click(player, moduleId, context, click)
}
