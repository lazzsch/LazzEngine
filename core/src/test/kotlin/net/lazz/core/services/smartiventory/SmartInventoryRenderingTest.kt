package net.lazz.core.services.smartiventory

import org.bukkit.event.inventory.InventoryClickEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SmartInventoryRenderingTest {
    @Test
    fun `diff distinguishes visual and handler only changes`() {
        val oldHandler: (InventoryClickEvent) -> Unit = {}
        val newHandler: (InventoryClickEvent) -> Unit = {}
        val old = mapOf(
            1 to SmartInventoryRenderCell("a", "paper", oldHandler),
            2 to SmartInventoryRenderCell("b", "stone", null)
        )
        val next = mapOf(
            1 to SmartInventoryRenderCell("a", "paper", newHandler),
            2 to SmartInventoryRenderCell("b", "diamond", null),
            3 to SmartInventoryRenderCell("c", "book", null)
        )

        val diff = SmartInventoryRenderDiffer.diff(old, next)

        assertEquals(setOf(2, 3), diff.itemSlots)
        assertEquals(setOf(1, 3), diff.handlerSlots)
        assertEquals(setOf(1, 2, 3), diff.changedSlots)
    }

    @Test
    fun `removed entries remove visual item and click handler`() {
        val handler: (InventoryClickEvent) -> Unit = {}
        val diff = SmartInventoryRenderDiffer.diff(
            mapOf(8 to SmartInventoryRenderCell("entry", "paper", handler)),
            emptyMap()
        )
        assertEquals(setOf(8), diff.itemSlots)
        assertEquals(setOf(8), diff.handlerSlots)
    }

    @Test
    fun `history is bounded and pop returns newest`() {
        val history = SmartInventoryHistory<Int>(2)
        history.push(1); history.push(2); history.push(3)
        assertEquals(2, history.size)
        assertEquals(3, history.pop())
        assertEquals(2, history.pop())
        assertFalse(history.pop() == 1)
        assertTrue(history.size == 0)
    }
}
