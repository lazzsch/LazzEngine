package net.lazz.core.services.module.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModuleResourceRegistryTest {

    @Test
    fun `resources close once in reverse order`() {
        val registry = ModuleResourceRegistry("demo")
        val closed = mutableListOf<String>()

        registry.registerAction("first") { closed += "first" }
        registry.registerAction("second") { closed += "second" }
        registry.registerAction("third") { closed += "third" }

        val report = registry.closeAll()
        assertTrue(report.success)
        assertEquals(listOf("third", "second", "first"), closed)
        assertTrue(registry.isClosed)
        assertEquals(0, registry.activeCount())

        val secondReport = registry.closeAll()
        assertEquals(0, secondReport.closed.size)
    }

    @Test
    fun `one failing resource does not prevent the rest from closing`() {
        val registry = ModuleResourceRegistry("demo")
        val closed = mutableListOf<String>()

        registry.registerAction("ok-1") { closed += "ok-1" }
        registry.registerAction("broken") { throw IllegalStateException("nope") }
        registry.registerAction("ok-2") { closed += "ok-2" }

        val report = registry.closeAll()
        assertFalse(report.success)
        assertEquals(1, report.failures.size)
        assertEquals("broken", report.failures.single().resource)
        assertEquals(listOf("ok-2", "ok-1"), closed)
    }

    @Test
    fun `registering after close fails`() {
        val registry = ModuleResourceRegistry("demo")
        registry.closeAll()

        assertFailsWith<IllegalStateException> {
            registry.registerAction("late") {}
        }
    }
}
