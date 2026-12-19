package net.lazz.api.module

import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack

/**
 * Custom button rendered inside the Core module detail menu (`/lm` -> module).
 *
 * Register an instance through [ModuleContext.registerMenuButton]. The Core keeps the
 * registration tied to the module generation and removes it when the module is disabled
 * or unloaded. [item] and [click] are called on the server thread.
 *
 * Example:
 * ```kotlin
 * class HologramMenuButton : ModuleMenuButton {
 *     override fun slot(): Int = 12
 *
 *     override fun item(player: Player, moduleId: String, context: ModuleContext): ItemStack =
 *         ItemStack(Material.END_CRYSTAL).apply {
 *             val meta = itemMeta ?: return@apply
 *             meta.setDisplayName("§bHolograms")
 *             meta.lore = listOf("§7Open the hologram menu.")
 *             itemMeta = meta
 *         }
 *
 *     override fun click(player: Player, moduleId: String, context: ModuleContext, click: ClickType) {
 *         player.performCommand("vh")
 *     }
 * }
 *
 * context.registerMenuButton(HologramMenuButton())
 * ```
 */
interface ModuleMenuButton {

    /**
     * Inventory slot in the module detail menu. Built-in Core actions and
     * SmartInventory reserved slots are ignored if they collide.
     */
    fun slot(): Int

    /** Builds the icon displayed for the module containing this button. */
    fun item(player: Player, moduleId: String, context: ModuleContext): ItemStack

    /** Handles a click on the registered slot. */
    fun click(player: Player, moduleId: String, context: ModuleContext, click: ClickType)
}
