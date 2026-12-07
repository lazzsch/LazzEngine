package net.lazz.core.services.module.runtime

import java.io.File
import java.nio.file.Files
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModuleJarReaderTest {

    private fun jar(
        root: File,
        name: String,
        descriptor: String?,
        extraEntries: Map<String, String> = emptyMap()
    ): File {
        val file = File(root, name)
        JarOutputStream(file.outputStream()).use { output ->
            if (descriptor != null) {
                output.putNextEntry(JarEntry("module-test.yml"))
                output.write(descriptor.toByteArray())
                output.closeEntry()
            }

            extraEntries.forEach { (entryName, content) ->
                output.putNextEntry(JarEntry(entryName))
                output.write(content.toByteArray())
                output.closeEntry()
            }
        }
        return file
    }

    @Test
    fun `valid descriptor with dependencies and exports is parsed`() {
        val root = Files.createTempDirectory("lazz-jar-test").toFile()
        val file = jar(
            root,
            "valid.jar",
            """
            id: lazzpvp
            name: LazzPvP
            main: net.lazz.pvp.PvpModule
            package: net.lazz.pvp
            version: 2.0.0
            exports:
              - net.lazz.pvp.api
            dependencies:
              - name: lazzcore
                version: ">=2.0.0 <3.0.0"
                required: true
              - name: optional-thing
                required: false
            """.trimIndent(),
            mapOf(
                "net/lazz/pvp/PvpModule.class" to "not-real-bytecode",
                "net/lazz/pvp/api/PvpApi.class" to "not-real-bytecode"
            )
        )

        val inspection = ModuleJarReader.inspect(file, expectedId = "lazzpvp")

        assertTrue(inspection.isValid)
        val descriptor = assertNotNull(inspection.descriptor)
        assertEquals("lazzpvp", descriptor.id)
        assertEquals(2, descriptor.dependencies.size)
        assertTrue(descriptor.dependencies.any { it.name == "lazzcore" && it.required })
        assertTrue(descriptor.dependencies.any { it.name == "optional-thing" && !it.required })
        assertEquals(listOf("net.lazz.pvp.api"), descriptor.exports)
    }

    @Test
    fun `legacy depends and softDepends are converted to requirements`() {
        val root = Files.createTempDirectory("lazz-jar-test").toFile()
        val file = jar(
            root,
            "legacy.jar",
            """
            id: legacy
            name: Legacy
            main: a.b.Main
            package: a.b
            version: 1.0.0
            depends: [required-one]
            softDepends: [optional-one]
            """.trimIndent(),
            mapOf("a/b/Main.class" to "x")
        )

        val descriptor = assertNotNull(ModuleJarReader.inspect(file).descriptor)
        assertTrue(descriptor.requirements().any { it.name == "required-one" && it.required })
        assertTrue(descriptor.requirements().any { it.name == "optional-one" && !it.required })
    }

    @Test
    fun `missing main class is blocking`() {
        val root = Files.createTempDirectory("lazz-jar-test").toFile()
        val file = jar(
            root,
            "broken.jar",
            """
            id: broken
            name: Broken
            main: a.b.Missing
            package: a.b
            version: 1.0.0
            """.trimIndent()
        )

        val inspection = ModuleJarReader.inspect(file)
        assertFalse(inspection.isValid)
        assertTrue(inspection.issues.any { it.blocking && it.message.contains("Main class") })
    }

    @Test
    fun `wrong expected id and reserved exports are blocking`() {
        val root = Files.createTempDirectory("lazz-jar-test").toFile()
        val file = jar(
            root,
            "wrong.jar",
            """
            id: one
            name: One
            main: a.b.Main
            package: a.b
            version: 1.0.0
            exports: [java.lang]
            """.trimIndent(),
            mapOf("a/b/Main.class" to "x")
        )

        val inspection = ModuleJarReader.inspect(file, expectedId = "two")
        assertFalse(inspection.isValid)
        assertTrue(inspection.issues.any { it.message.contains("expected") })
        assertTrue(inspection.issues.any { it.message.contains("reserved package") })
    }

    @Test
    fun `missing descriptor is reported`() {
        val root = Files.createTempDirectory("lazz-jar-test").toFile()
        val file = jar(root, "nodesc.jar", null, mapOf("a/b/Main.class" to "x"))

        val inspection = ModuleJarReader.inspect(file)
        assertFalse(inspection.isValid)
        assertNull(inspection.descriptor)
    }

    @Test
    fun `exported package without classes is blocking`() {
        val root = Files.createTempDirectory("lazz-jar-test").toFile()
        val file = jar(
            root,
            "emptyexports.jar",
            """
            id: emptyexports
            name: EmptyExports
            main: a.b.Main
            package: a.b
            version: 1.0.0
            exports: [a.b.api]
            """.trimIndent(),
            mapOf("a/b/Main.class" to "x")
        )

        val inspection = ModuleJarReader.inspect(file)
        assertFalse(inspection.isValid)
        assertTrue(inspection.issues.any { it.message.contains("no classes") })
    }
}
