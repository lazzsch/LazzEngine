package net.lazz.core.services.module.runtime

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Validates the real example artifacts when they have been built. This test is skipped
 * in environments that only build `:core`.
 */
class ExampleJarValidationTest {

    private fun exampleJar(path: String): File {
        val fromCore = File("../examples/$path")
        return if (fromCore.exists()) fromCore else File("examples/$path")
    }

    @Test
    fun `example jars satisfy the V2 descriptor and API split`() {
        val pvpJar = exampleJar("lazz-pvp/build/libs/lazz-pvp.jar")
        val combatJar = exampleJar("lazz-combat/build/libs/lazz-combat.jar")
        val chatJar = exampleJar("lazz-chat/build/libs/lazz-chat.jar")

        assumeTrue(pvpJar.exists() && combatJar.exists() && chatJar.exists())

        val pvp = ModuleJarReader.inspect(pvpJar, expectedId = "lazzpvp")
        assertTrue(pvp.isValid, pvp.issues.joinToString { it.message })
        val pvpDescriptor = assertNotNull(pvp.descriptor)
        assertTrue(pvpDescriptor.exports.contains("net.lazz.examples.pvp.api"))
        assertTrue(pvp.classes.any { it.startsWith("net.lazz.examples.pvp.api.") })

        val combat = ModuleJarReader.inspect(combatJar, expectedId = "lazzcombat")
        assertTrue(combat.isValid, combat.issues.joinToString { it.message })
        val combatDescriptor = assertNotNull(combat.descriptor)
        val dependency = assertNotNull(combatDescriptor.requirements().firstOrNull { it.name == "lazzpvp" })
        assertEquals(">=1.0.0 <2.0.0", dependency.constraint.expression)

        // The consumer jar must not contain a second copy of the provider API.
        assertTrue(combat.classes.none { it.startsWith("net.lazz.examples.pvp.api") })

        val chat = ModuleJarReader.inspect(chatJar, expectedId = "lazzchat")
        assertTrue(chat.isValid, chat.issues.joinToString { it.message })
    }
}
