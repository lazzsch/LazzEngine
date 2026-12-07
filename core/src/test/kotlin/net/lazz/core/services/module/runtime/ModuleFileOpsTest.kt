package net.lazz.core.services.module.runtime

import java.nio.file.Files
import java.nio.file.AtomicMoveNotSupportedException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ModuleFileOpsTest {

    @Test
    fun `replace writes the whole new file and removes staging files`() {
        val root = Files.createTempDirectory("lazz-fileops").toFile()
        val source = java.io.File(root, "new.jar").apply { writeText("new-content") }
        val target = java.io.File(root, "current.jar").apply { writeText("old-content") }

        ModuleFileOps.replace(source, target)

        assertEquals("new-content", target.readText())
        assertTrue(target.parentFile.listFiles().orEmpty().none { it.name.contains(".tmp-") })
    }

    @Test
    fun `unsupported atomic replacement fails closed without changing active jar`() {
        val root = Files.createTempDirectory("lazz-fileops-no-atomic-move").toFile()
        val source = java.io.File(root, "new.jar").apply { writeText("new-content") }
        val target = java.io.File(root, "current.jar").apply { writeText("old-content") }

        assertFailsWith<AtomicMoveNotSupportedException> {
            ModuleFileOps.replace(source, target) { from, to ->
                throw AtomicMoveNotSupportedException(from.toString(), to.toString(), "test filesystem")
            }
        }

        assertEquals("old-content", target.readText())
        assertTrue(target.parentFile.listFiles().orEmpty().none { it.name.contains(".tmp-") })
    }

    @Test
    fun `atomic support preflight fails before any active target is touched`() {
        val root = Files.createTempDirectory("lazz-fileops-preflight").toFile()
        val target = java.io.File(root, "current.jar").apply { writeText("active-generation") }

        assertFailsWith<AtomicMoveNotSupportedException> {
            ModuleFileOps.requireAtomicReplaceSupport(target) { from, to ->
                throw AtomicMoveNotSupportedException(from.toString(), to.toString(), "test filesystem")
            }
        }

        assertEquals("active-generation", target.readText())
        assertTrue(target.parentFile.listFiles().orEmpty().none { it.name.startsWith(".lazz-atomic-probe-") })
    }
}
