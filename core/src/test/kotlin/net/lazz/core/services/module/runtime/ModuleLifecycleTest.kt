package net.lazz.core.services.module.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModuleLifecycleTest {

    @Test
    fun `happy path through the full lifecycle`() {
        val lifecycle = ModuleLifecycle("demo")

        assertEquals(ModuleState.DISCOVERED, lifecycle.state)
        lifecycle.transition(ModuleState.VALIDATING)
        lifecycle.transition(ModuleState.LOADING)
        lifecycle.transition(ModuleState.LOADED)
        lifecycle.transition(ModuleState.ENABLING)
        lifecycle.transition(ModuleState.ENABLED)
        lifecycle.transition(ModuleState.QUIESCING)
        lifecycle.transition(ModuleState.DISABLING)
        lifecycle.transition(ModuleState.DISABLED)
        lifecycle.transition(ModuleState.UNLOADING)
        lifecycle.transition(ModuleState.UNLOADED)

        assertEquals(ModuleState.UNLOADED, lifecycle.state)
        assertTrue(lifecycle.snapshot().history.size >= 10)
    }

    @Test
    fun `invalid transitions are rejected`() {
        val lifecycle = ModuleLifecycle("demo")

        assertFailsWith<InvalidModuleTransitionException> {
            lifecycle.transition(ModuleState.ENABLED)
        }

        lifecycle.transition(ModuleState.VALIDATING)
        assertFailsWith<InvalidModuleTransitionException> {
            lifecycle.transition(ModuleState.ENABLED)
        }
    }

    @Test
    fun `failure records the cause and can recover via unload`() {
        val lifecycle = ModuleLifecycle("demo")
        lifecycle.transition(ModuleState.VALIDATING)
        lifecycle.transition(ModuleState.LOADING)
        lifecycle.fail("boom")

        assertEquals(ModuleState.FAILED, lifecycle.state)
        assertEquals("boom", lifecycle.snapshot().lastError)

        lifecycle.transition(ModuleState.UNLOADING)
        lifecycle.transition(ModuleState.UNLOADED)
        assertEquals(null, lifecycle.snapshot().lastError)
    }

    @Test
    fun `generation increments only when requested`() {
        val lifecycle = ModuleLifecycle("demo")
        assertEquals(0, lifecycle.generation)
        assertEquals(1, lifecycle.nextGeneration())
        assertEquals(2, lifecycle.nextGeneration())

        lifecycle.fail("x")
        assertTrue(lifecycle.state == ModuleState.FAILED)
        assertTrue(!lifecycle.tryTransition(ModuleState.ENABLED, "invalid"))
    }
}
