package net.lazz.modules.voxypoints.menu

import net.lazz.core.services.smartiventory.SmartInventory
import org.bukkit.Material
import org.bukkit.inventory.ItemStack

object VoxyPointsMenuStyle {

    private fun borderSlots(rows: Int): Set<Int> {
        val slots = mutableSetOf<Int>()

        for (row in 0 until rows) {
            for (column in 0 until 9) {
                if (row == 0 || row == rows - 1 || column == 0 || column == 8) {
                    slots += row * 9 + column
                }
            }
        }

        return slots
    }

    fun applyBackdrop(
        menu: SmartInventory,
        reservedSlots: Set<Int> = emptySet(),
        rows: Int = menu.rows
    ) {
        val protectedSlots = reservedSlots.toMutableSet()

        for (slot in 0 until rows * 9) {
            if (slot !in protectedSlots) {
                menu.setCustomItem(slot, { frameItem() })
            }
        }
    }

    fun applyFrame(
        menu: SmartInventory,
        reservedSlots: Set<Int> = emptySet(),
        rows: Int = menu.rows
    ) {
        val protectedSlots = reservedSlots.toMutableSet()

        borderSlots(rows).forEach { slot ->
            if (slot !in protectedSlots) {
                menu.setCustomItem(slot, { frameItem() })
            }
        }
    }

    fun footerSlots(rows: Int = 6): Set<Int> {
        val safeRows = rows.coerceAtLeast(1)
        val base = (safeRows - 1) * 9
        return (base until base + 9).toSet()
    }

    fun frameItem(): ItemStack {
        return SmartInventory.createItem(Material.GRAY_STAINED_GLASS_PANE, " ")
    }
}
