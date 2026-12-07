package net.lazz.core.scanner

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ServiceHookRunnerTest {
    private class Fixture(private val name: String, private val events: MutableList<String>, private val failure: Throwable? = null) {
        fun load() {
            events += "load:$name"
            failure?.let { throw it }
        }

        fun disable() { events += "disable:$name" }
    }

    @Test
    fun `load failure propagates original cause and unwinds partial services`() {
        val events = mutableListOf<String>()
        val rootCause = IllegalStateException("native load failed")
        val earlier = Fixture("earlier", events)
        val failing = Fixture("failing", events, rootCause)
        val load = listOf(earlier to Fixture::class.java.getDeclaredMethod("load"), failing to Fixture::class.java.getDeclaredMethod("load"))
        val disable = listOf(earlier to Fixture::class.java.getDeclaredMethod("disable"), failing to Fixture::class.java.getDeclaredMethod("disable"))
        var rolledBack = false

        val thrown = runCatching {
            ServiceHookRunner.runLoad(load, disable) { rolledBack = true }
        }.exceptionOrNull()

        assertSame(rootCause, thrown)
        assertTrue(rolledBack)
        assertEquals(listOf("load:earlier", "load:failing", "disable:failing", "disable:earlier"), events)
    }
}
