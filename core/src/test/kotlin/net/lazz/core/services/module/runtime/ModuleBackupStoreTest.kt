package net.lazz.core.services.module.runtime

import java.nio.file.Files
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import java.util.jar.JarFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ModuleBackupStoreTest {

    @Test
    fun `backup list restore and prune`() {
        val root = Files.createTempDirectory("lazz-backup-test").toFile()
        val store = ModuleBackupStore(root, keepPerModule = 2)

        val jar = java.io.File(root, "module.jar")
        fun writeJar(text: String) = JarOutputStream(jar.outputStream()).use { out ->
            out.putNextEntry(JarEntry("payload.txt")); out.write(text.toByteArray()); out.closeEntry()
        }
        writeJar("version-one")

        val first = store.backup("demo", "1.0.0", jar)
        Thread.sleep(2)
        val second = store.backup("demo", "1.1.0", jar)
        Thread.sleep(2)
        val third = store.backup("demo", "1.2.0", jar)

        assertEquals(2, store.list("demo").size)
        assertEquals(third.version, store.latest("demo")?.version)

        writeJar("corrupted")
        store.restore(second, jar)
        JarFile(jar).use { restored ->
            assertEquals("version-one", restored.getInputStream(restored.getJarEntry("payload.txt")).reader().readText())
        }

        assertTrue(store.list("demo").none { it.version == "1.0.0" })
        assertNotNull(store.latest("demo"))
    }

    @Test
    fun `corrupt jar and modified backup are rejected without replacing valid backups`() {
        val root = Files.createTempDirectory("lazz-backup-corrupt").toFile()
        val store = ModuleBackupStore(root)
        val jar = java.io.File(root, "valid.jar")
        JarOutputStream(jar.outputStream()).use { out -> out.putNextEntry(JarEntry("x")); out.write(1); out.closeEntry() }
        val backup = store.backup("demo", "1.0.0", jar)
        val corrupt = java.io.File(root, "corrupt.jar").apply { writeText("not a zip") }
        kotlin.test.assertFailsWith<Exception> { store.backup("demo", "2.0.0", corrupt) }
        assertEquals(listOf(backup.file), store.list("demo").map { it.file })
        backup.file.writeText("modified")
        assertTrue(store.list("demo").isEmpty())
        kotlin.test.assertFailsWith<IllegalArgumentException> { store.restore(backup, jar) }
    }
}
