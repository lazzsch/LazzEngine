package net.lazz.core.services.module.runtime

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ModulePathSafetyTest {

    @Test
    fun `normal relative paths resolve inside the module folder`() {
        val root = Files.createTempDirectory("lazz-path").toFile()
        assertNotNull(ModulePathSafety.resolve(root, "config.yml"))
        assertNotNull(ModulePathSafety.resolve(root, "messages/en_us.json"))
    }

    @Test
    fun `path traversal and absolute paths are rejected`() {
        val root = Files.createTempDirectory("lazz-path").toFile()

        assertNull(ModulePathSafety.resolve(root, "../escape.txt"))
        assertNull(ModulePathSafety.resolve(root, "messages/../../escape.txt"))
        assertNull(ModulePathSafety.resolve(root, "/etc/passwd"))
        assertNull(ModulePathSafety.resolve(root, "messages\\..\\escape.txt"))
        assertNull(ModulePathSafety.resolve(root, "messages//en_us.json"))
    }
}
