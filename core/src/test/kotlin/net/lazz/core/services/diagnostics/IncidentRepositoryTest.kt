package net.lazz.core.services.diagnostics

import net.lazz.api.diagnostics.DiagnosticServerInfo
import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.api.diagnostics.DiagnosticSourceType
import net.lazz.api.diagnostics.DiagnosticStatus
import net.lazz.api.diagnostics.ServerEnvironment
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IncidentRepositoryTest {

    private val roots = mutableListOf<java.io.File>()

    private fun repository(days: Int = 30, max: Int = 100): IncidentRepository {
        val root = Files.createTempDirectory("lazz-diag-repo").toFile()
        roots += root
        return IncidentRepository(root, days, max) { _, _ -> }
    }

    private fun record(id: String, fingerprint: String = id, seen: Long = System.currentTimeMillis()) =
        IncidentRecord(
            incidentId = id,
            shortId = "LZ-$id",
            fingerprint = fingerprint,
            severity = DiagnosticSeverity.ERROR,
            status = DiagnosticStatus.OPEN,
            server = DiagnosticServerInfo("test", "Test", environment = ServerEnvironment.TESTING),
            sourceType = DiagnosticSourceType.MODULE,
            moduleId = "demo",
            moduleVersion = "1.0.0",
            service = "DemoService",
            operation = "run",
            category = "module-enable",
            exceptionType = "java.lang.IllegalStateException",
            message = "failure token=secret",
            className = "Demo",
            methodName = "run",
            fileName = "Demo.kt",
            lineNumber = 10,
            stackTrace = "at Demo.run(Demo.kt:10)",
            causeChain = emptyList(),
            suppressed = emptyList(),
            thread = "main",
            firstSeenAt = seen,
            lastSeenAt = seen,
            occurrences = 3,
            attributes = mapOf("player" to "one"),
            correlationId = null,
            notificationState = "SENT",
            now = seen
        )

    @AfterTest
    fun cleanup() {
        roots.forEach { it.deleteRecursively() }
    }

    @Test
    fun `persists and reloads the latest snapshot per incident`() {
        val repo = repository()
        repo.persist(record("LZ-1"))
        repo.persist(record("LZ-2"))
        repo.close()

        Timeouts.await { repo.load().size >= 2 }
        val loaded = repo.load().associateBy { it.incidentId }
        assertEquals(setOf("LZ-1", "LZ-2"), loaded.keys)
        assertEquals(3, loaded["LZ-1"]?.occurrences)
        assertEquals("module-enable", loaded["LZ-1"]?.category)
        assertEquals(0, repo.failedWrites())
    }

    @Test
    fun `corrupt lines are skipped without losing valid records`() {
        val root = Files.createTempDirectory("lazz-diag-corrupt").toFile()
        roots += root
        root.mkdirs()
        val file = java.io.File(root, "incidents-20261210.jsonl")
        file.writeText("not json\n" + "{\"schema\":1}\n")

        val repo = IncidentRepository(root, 30, 100) { _, _ -> }
        repo.persist(record("LZ-3"))
        repo.close()
        Timeouts.await { repo.load().any { it.incidentId == "LZ-3" } }

        assertTrue(repo.load().any { it.incidentId == "LZ-3" })
    }

    @Test
    fun `old records without notification references are normalized`() {
        val root = Files.createTempDirectory("lazz-diag-old").toFile()
        roots += root
        root.mkdirs()
        val gson = com.google.gson.Gson()
        val obj = gson.toJsonTree(record("LZ-OLD")).asJsonObject
        obj.remove("notificationRefs")
        val line = com.google.gson.JsonObject().apply {
            addProperty("schema", 1)
            add("record", obj)
        }
        java.io.File(root, "incidents-20261210.jsonl").writeText(gson.toJson(line) + "\n")

        val repo = IncidentRepository(root, 30, 100) { _, _ -> }
        val loaded = repo.load()
        repo.close()

        assertEquals(1, loaded.size)
        assertTrue(loaded.first().notificationRefs.isEmpty())
        assertEquals(3, loaded.first().occurrences)
    }

    @Test
    fun `retention removes expired segments`() {
        val root = Files.createTempDirectory("lazz-diag-retention").toFile()
        roots += root
        root.mkdirs()
        val expired = java.io.File(root, "incidents-20200101.jsonl")
        expired.writeText("{}")
        val repo = IncidentRepository(root, 7, 100) { _, _ -> }
        repo.pruneByRetention()
        repo.close()

        assertTrue(!expired.exists())
    }

    @Test
    fun `maximum incidents is applied on load`() {
        val repo = repository(max = 2)
        repo.persist(record("A", seen = 1))
        repo.persist(record("B", seen = 2))
        repo.persist(record("C", seen = 3))
        repo.close()

        Timeouts.await { repo.load().size == 2 }
        assertEquals(setOf("B", "C"), repo.load().map { it.incidentId }.toSet())
    }
}

object Timeouts {
    fun await(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(20)
        }
        throw AssertionError("Condition not met within ${timeoutMs}ms")
    }
}
