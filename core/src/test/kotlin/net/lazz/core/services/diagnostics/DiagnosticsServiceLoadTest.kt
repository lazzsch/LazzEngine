package net.lazz.core.services.diagnostics

import net.lazz.core.Core
import net.lazz.core.services.file.FileObject
import net.lazz.core.services.file.FileService
import org.bukkit.Server
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.plugin.PluginManager
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Infrastructure load tests. These use a mocked Core only for the service shell; all
 * capture, grouping, persistence and query logic under test is the production code.
 */
class DiagnosticsServiceLoadTest {

    private fun service(
        storage: Boolean = false,
        maxIncidents: Int = 50_000
    ): Pair<DiagnosticsService, java.io.File> {
        val dataFolder = Files.createTempDirectory("lazz-diag-load").toFile()
        val yaml = YamlConfiguration().apply {
            set("server.id", "load-test")
            set("server.name", "Load Test")
            set("server.environment", "TESTING")
            set("diagnostics.enabled", true)
            set("diagnostics.storage.enabled", storage)
            set("diagnostics.storage.maximum-incidents", maxIncidents)
            set("diagnostics.notifications.in-game.enabled", false)
            set("diagnostics.discord.enabled", false)
        }
        val fileObject = mock(FileObject::class.java) as FileObject<YamlConfiguration>
        `when`(fileObject.ensureDefaults(false)).thenReturn(fileObject)
        `when`(fileObject.yaml()).thenReturn(yaml)

        val fileService = mock(FileService::class.java)
        `when`(fileService.getYaml("diagnostics.yml")).thenReturn(fileObject)

        val pluginManager = mock(PluginManager::class.java)
        val server = mock(Server::class.java)
        `when`(server.pluginManager).thenReturn(pluginManager)

        val core = mock(Core::class.java)
        `when`(core.logger).thenReturn(mock(Logger::class.java))
        `when`(core.fileService).thenReturn(fileService)
        `when`(core.dataFolder).thenReturn(dataFolder)
        `when`(core.server).thenReturn(server)

        val diagnostics = DiagnosticsService(core)
        diagnostics.onLoad()
        diagnostics.onEnable()
        return diagnostics to dataFolder
    }

    private fun percentile(values: LongArray, fraction: Double): Long {
        if (values.isEmpty()) return 0
        values.sort()
        return values[((values.size - 1) * fraction).toInt()]
    }

    private fun alpha(value: Int): String {
        var current = value
        val result = StringBuilder()
        do {
            result.append(('a'.code + current % 26).toChar())
            current /= 26
        } while (current > 0)
        return result.reverse().toString()
    }

    @Test
    fun `ten thousand distinct incidents and one hundred thousand repeats`() {
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getProperty("lazz.load.test") == "true")
        val (diagnostics, dataFolder) = service()
        try {
            val distinctSamples = LongArray(1_000)
            val distinctStart = System.nanoTime()
            repeat(10_000) { index ->
                val start = System.nanoTime()
                diagnostics.report(
                    severity = net.lazz.api.diagnostics.DiagnosticSeverity.ERROR,
                    message = "Distinct load failure ${alpha(index)}",
                    service = "LoadTest",
                    operation = "distinct",
                    throwable = IllegalStateException("distinct failure ${alpha(index)}")
                )
                if (index % 10 == 0) distinctSamples[index / 10] = System.nanoTime() - start
            }
            val distinctMs = (System.nanoTime() - distinctStart) / 1_000_000
            val afterDistinct = diagnostics.statistics()
            assertEquals(10_000, afterDistinct.totalIncidents)

            val repeatSamples = LongArray(1_000)
            val repeatStart = System.nanoTime()
            repeat(100_000) { index ->
                val start = System.nanoTime()
                diagnostics.report(
                    severity = net.lazz.api.diagnostics.DiagnosticSeverity.ERROR,
                    message = "Repeated load failure request=$index",
                    service = "LoadTest",
                    operation = "repeat",
                    throwable = IllegalArgumentException("repeated load failure $index")
                )
                if (index % 100 == 0) repeatSamples[index / 100] = System.nanoTime() - start
            }
            val repeatMs = (System.nanoTime() - repeatStart) / 1_000_000
            val afterRepeat = diagnostics.statistics()
            assertEquals(10_001, afterRepeat.totalIncidents)
            val repeated = diagnostics.query(service = "LoadTest", limit = 500)
                .first { it.message.startsWith("Repeated load failure") }
            assertEquals(100_000, repeated.occurrences)

            // Administrative queries while a concurrent reporter is active.
            val running = AtomicBoolean(true)
            val queries = AtomicInteger()
            val queryWorker = Executors.newSingleThreadExecutor().submit {
                while (running.get()) {
                    diagnostics.statistics()
                    diagnostics.query(limit = 20, sort = DiagnosticsService.Sort.SEVERITY)
                    queries.incrementAndGet()
                }
            }
            val concurrentStart = System.nanoTime()
            val reporters = Executors.newFixedThreadPool(8)
            val futures = (1..8).map { module ->
                reporters.submit {
                    repeat(2_000) { index ->
                        diagnostics.report(
                            severity = net.lazz.api.diagnostics.DiagnosticSeverity.WARNING,
                            message = "Concurrent module=$module request=$index",
                            service = "LoadTest",
                            moduleId = "loadmodule$module",
                            operation = "concurrent"
                        )
                    }
                }
            }
            futures.forEach { it.get(60, TimeUnit.SECONDS) }
            val concurrentMs = (System.nanoTime() - concurrentStart) / 1_000_000
            running.set(false)
            queryWorker.get(10, TimeUnit.SECONDS)
            reporters.shutdown()

            val usedBytes = dataFolder.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            val heap = Runtime.getRuntime()
            val usedHeap = (heap.totalMemory() - heap.freeMemory()) / 1024 / 1024

            println(
                "LOAD_SERVICE distinct=10000 distinctMs=$distinctMs " +
                    "p50=${percentile(distinctSamples.map { it / 1_000 }.toLongArray(), 0.50)}us " +
                    "p95=${percentile(distinctSamples.map { it / 1_000 }.toLongArray(), 0.95)}us " +
                    "p99=${percentile(distinctSamples.map { it / 1_000 }.toLongArray(), 0.99)}us " +
                    "repeats=100000 repeatMs=$repeatMs " +
                    "p95=${percentile(repeatSamples.map { it / 1_000 }.toLongArray(), 0.95)}us " +
                    "concurrentReports=16000 concurrentMs=$concurrentMs queries=${queries.get()} " +
                    "heapMb=$usedHeap diskBytes=$usedBytes incidents=${afterRepeat.totalIncidents}"
            )
            assertTrue(distinctMs < 60_000)
            assertTrue(repeatMs < 60_000)
        } finally {
            diagnostics.onDisable()
            dataFolder.deleteRecursively()
        }
    }

    @Test
    fun `ten thousand repository records with bounded queue and replay`() {
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getProperty("lazz.load.test") == "true")
        val root = Files.createTempDirectory("lazz-diag-load-repo").toFile()
        val repository = IncidentRepository(root, 30, 20_000) { _, _ -> }
        try {
            val start = System.nanoTime()
            repeat(10_000) { index ->
                while (repository.pendingWrites() > 3_000) Thread.sleep(2)
                repository.persist(record("LZ-$index", index.toLong()))
            }
            while (repository.pendingWrites() > 0) Thread.sleep(10)
            repository.close()
            val writeMs = (System.nanoTime() - start) / 1_000_000
            val bytes = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

            val replayStart = System.nanoTime()
            val loaded = repository.load()
            val replayMs = (System.nanoTime() - replayStart) / 1_000_000
            assertEquals(10_000, loaded.size)
            println(
                "LOAD_REPOSITORY records=10000 writeMs=$writeMs replayMs=$replayMs " +
                    "bytes=$bytes dropped=${repository.droppedWrites()} failed=${repository.failedWrites()}"
            )
            assertTrue(writeMs < 120_000)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun record(id: String, order: Long) = IncidentRecord(
        incidentId = id,
        shortId = "LZ-$order",
        fingerprint = id,
        severity = net.lazz.api.diagnostics.DiagnosticSeverity.ERROR,
        status = net.lazz.api.diagnostics.DiagnosticStatus.OPEN,
        server = net.lazz.api.diagnostics.DiagnosticServerInfo("load", "Load"),
        sourceType = net.lazz.api.diagnostics.DiagnosticSourceType.MODULE,
        moduleId = "loadmodule",
        moduleVersion = "1.0.0",
        service = "LoadTest",
        operation = "replay",
        category = "load",
        exceptionType = "java.lang.IllegalStateException",
        message = "record $order",
        className = "LoadTest",
        methodName = "run",
        fileName = "LoadTest.kt",
        lineNumber = 1,
        stackTrace = "at LoadTest.run(LoadTest.kt:1)",
        causeChain = emptyList(),
        suppressed = emptyList(),
        thread = "test",
        firstSeenAt = order,
        lastSeenAt = order,
        occurrences = 1,
        attributes = mapOf("index" to order.toString()),
        correlationId = null,
        notificationState = "LOCAL_ONLY",
        now = order
    )
}
