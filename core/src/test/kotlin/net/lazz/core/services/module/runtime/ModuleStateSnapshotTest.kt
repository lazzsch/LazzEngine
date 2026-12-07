package net.lazz.core.services.module.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ModuleStateSnapshotTest {

    @Test
    fun `plain loader independent data is accepted`() {
        val snapshot = ModuleStateSnapshot(
            schemaVersion = 2,
            data = mapOf(
                "players" to listOf(
                    mapOf("id" to "uuid", "inCombat" to true, "until" to 123L)
                )
            )
        )

        assertTrue(snapshot.data.isNotEmpty())
    }

    @Test
    fun `runtime objects belonging to a module loader are rejected`() {
        class OldLoaderObject

        assertFailsWith<IllegalArgumentException> {
            ModuleStateSnapshot(1, mapOf("bad" to OldLoaderObject()))
        }
    }

    @Test
    fun `non string map keys are rejected`() {
        assertFailsWith<IllegalArgumentException> {
            ModuleStateSnapshot(1, mapOf("bad" to mapOf(1 to "value")))
        }
    }

    @Test
    fun `snapshots carry unique ids by default`() {
        val first = ModuleStateSnapshot(1, emptyMap())
        val second = ModuleStateSnapshot(1, emptyMap())

        assertNotEquals(first.id, second.id)
    }

    @Test
    fun `explicit snapshot id is preserved`() {
        val snapshot = ModuleStateSnapshot(1, emptyMap(), "snap-1")

        assertEquals("snap-1", snapshot.id)
    }

    @Test
    fun `snapshot detaches nested mutable input`() {
        val nested = mutableListOf<Any?>("before")
        val source = linkedMapOf<String, Any?>("nested" to nested)
        val snapshot = net.lazz.api.module.state.ModuleStateSnapshot(1, source, "stable")
        nested[0] = "after"
        source["new"] = true
        assertEquals(listOf("before"), snapshot.data["nested"])
        assertTrue("new" !in snapshot.data)
        assertFailsWith<UnsupportedOperationException> {
            @Suppress("UNCHECKED_CAST")
            (snapshot.data["nested"] as MutableList<Any?>).add("mutation")
        }
    }

    @Test
    fun `snapshot rejects cycles and configured size overflow`() {
        val cyclic = mutableListOf<Any?>()
        cyclic.add(cyclic)
        assertFailsWith<IllegalArgumentException> {
            net.lazz.api.module.state.SnapshotData.copy(mapOf("cycle" to cyclic))
        }
        assertFailsWith<IllegalArgumentException> {
            net.lazz.api.module.state.SnapshotData.copy(
                mapOf("value" to "long"),
                net.lazz.api.module.state.SnapshotData.Limits(maxStringChars = 2)
            )
        }
    }

    @Test
    fun `api stateful modules default to strict policy`() {
        val module = object : net.lazz.api.module.state.StatefulModule {
            override fun exportState() = net.lazz.api.module.state.ModuleStateSnapshot(1, emptyMap())

            override fun restoreState(snapshot: net.lazz.api.module.state.ModuleStateSnapshot) {}
        }

        assertEquals(net.lazz.api.module.state.ModuleStatePolicy.STRICT, module.statePolicy)
    }
}
