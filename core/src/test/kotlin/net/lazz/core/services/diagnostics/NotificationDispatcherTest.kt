package net.lazz.core.services.diagnostics

import net.lazz.api.diagnostics.DiagnosticServerInfo
import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.api.diagnostics.DiagnosticSnapshot
import net.lazz.api.diagnostics.DiagnosticSourceType
import net.lazz.api.diagnostics.DiagnosticStatus
import net.lazz.api.diagnostics.ServerEnvironment
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NotificationDispatcherTest {

    private fun destination(
        id: String = "errors",
        enabled: Boolean = true,
        severities: Set<DiagnosticSeverity> = setOf(DiagnosticSeverity.ERROR, DiagnosticSeverity.CRITICAL),
        minInterval: Long = 0,
        maxPerMinute: Int = 10
    ) = DiscordDestination(
        id = id,
        enabled = enabled,
        webhookEnv = null,
        webhookUrl = "https://example.invalid/webhook",
        severities = severities,
        minimumIntervalSeconds = minInterval,
        maximumMessagesPerMinute = maxPerMinute,
        includeModules = emptySet(),
        excludeModules = emptySet(),
        includeServices = emptySet(),
        excludeServices = emptySet(),
        language = null
    )

    private fun config(
        enabled: Boolean = true,
        notifications: DiscordNotifications = DiscordNotifications(),
        destinations: List<DiscordDestination> = listOf(destination())
    ) = DiagnosticsConfig(
        server = DiagnosticServerInfo("test", "Test", environment = ServerEnvironment.TESTING),
        discordEnabled = enabled,
        discordNotifications = notifications,
        destinations = destinations
    )

    private fun incident(
        id: String = "LZ-1",
        severity: DiagnosticSeverity = DiagnosticSeverity.ERROR,
        moduleId: String? = "demo",
        service: String? = "DemoService"
    ) = DiagnosticSnapshot(
        incidentId = id,
        shortId = id,
        fingerprint = id,
        severity = severity,
        status = DiagnosticStatus.OPEN,
        server = DiagnosticServerInfo("test", "Test", environment = ServerEnvironment.TESTING),
        sourceType = DiagnosticSourceType.MODULE,
        moduleId = moduleId,
        service = service,
        message = "failure",
        firstSeenAt = System.currentTimeMillis(),
        lastSeenAt = System.currentTimeMillis(),
        occurrences = 1
    )

    private fun dispatcher(
        settings: DiagnosticsConfig,
        states: MutableList<String> = mutableListOf(),
        provider: (DiscordDestination, NotificationMessage) -> NotificationResult
    ) = NotificationDispatcher(
        config = { settings },
        provider = NotificationProvider { destination, message -> provider(destination, message) },
        onState = { _, state -> states += state },
        log = { _, _ -> }
    )

    @Test
    fun `disabled discord does not enqueue`() {
        val calls = AtomicInteger()
        val dispatcher = dispatcher(config(enabled = false)) { _: DiscordDestination, _: NotificationMessage ->
            calls.incrementAndGet()
            NotificationResult(true)
        }
        try {
            assertEquals(0, dispatcher.enqueue(incident(), NotificationKind.NEW))
            Thread.sleep(300)
            assertEquals(0, calls.get())
        } finally {
            dispatcher.close()
        }
    }

    @Test
    fun `eligible destination receives one notification and state is updated`() {
        val calls = AtomicInteger()
        val states = mutableListOf<String>()
        val dispatcher = dispatcher(config(), states) { destination: DiscordDestination, _: NotificationMessage ->
            assertEquals("errors", destination.id)
            calls.incrementAndGet()
            NotificationResult(true, httpStatus = 204)
        }
        try {
            assertEquals(1, dispatcher.enqueue(incident(), NotificationKind.NEW))
            Timeouts.await { calls.get() == 1 }
            Timeouts.await { states.contains("SENT") }
        } finally {
            dispatcher.close()
        }
    }

    @Test
    fun `severity module and service filters are applied`() {
        val calls = AtomicInteger()
        val settings = config(
            destinations = listOf(
                destination(severities = setOf(DiagnosticSeverity.CRITICAL)),
                destination(id = "module-only", severities = setOf(DiagnosticSeverity.ERROR))
                    .copy(includeModules = setOf("other")),
                destination(id = "service-only", severities = setOf(DiagnosticSeverity.ERROR))
                    .copy(excludeServices = setOf("demoservice"))
            )
        )
        val dispatcher = dispatcher(settings) { _: DiscordDestination, _: NotificationMessage ->
            calls.incrementAndGet()
            NotificationResult(true)
        }
        try {
            assertEquals(0, dispatcher.enqueue(incident(), NotificationKind.NEW))
            Thread.sleep(300)
            assertEquals(0, calls.get())
        } finally {
            dispatcher.close()
        }
    }

    @Test
    fun `rate limit drops duplicate burst traffic`() {
        val calls = AtomicInteger()
        val dispatcher = dispatcher(
            config(destinations = listOf(destination(maxPerMinute = 1)))
        ) { _: DiscordDestination, _: NotificationMessage ->
            calls.incrementAndGet()
            NotificationResult(true)
        }
        try {
            dispatcher.enqueue(incident("LZ-1"), NotificationKind.NEW)
            dispatcher.enqueue(incident("LZ-2"), NotificationKind.NEW)
            dispatcher.enqueue(incident("LZ-3"), NotificationKind.NEW)
            Timeouts.await { dispatcher.droppedCount() >= 1 }
            assertEquals(1, calls.get())
        } finally {
            dispatcher.close()
        }
    }

    @Test
    fun `retryable provider failures are retried with bounded attempts`() {
        val calls = AtomicInteger()
        val dispatcher = dispatcher(config()) { _: DiscordDestination, _: NotificationMessage ->
            if (calls.incrementAndGet() < 3) {
                NotificationResult(false, error = "temporary")
            } else {
                NotificationResult(true)
            }
        }
        try {
            dispatcher.enqueue(incident(), NotificationKind.NEW)
            Timeouts.await(8_000) { dispatcher.sentCount() == 1L }
            assertEquals(3, calls.get())
        } finally {
            dispatcher.close()
        }
    }

    @Test
    fun `permanent provider failure is not retried`() {
        val calls = AtomicInteger()
        val dispatcher = dispatcher(config()) { _: DiscordDestination, _: NotificationMessage ->
            calls.incrementAndGet()
            NotificationResult(false, httpStatus = 403, permanent = true, error = "forbidden")
        }
        try {
            dispatcher.enqueue(incident(), NotificationKind.NEW)
            Timeouts.await { dispatcher.failedCount() == 1L }
            assertEquals(1, calls.get())
            assertEquals("forbidden", dispatcher.lastError())
        } finally {
            dispatcher.close()
        }
    }

    @Test
    fun `queue saturation drops instead of growing without bound`() {
        val release = java.util.concurrent.CountDownLatch(1)
        val dispatcher = dispatcher(config(destinations = listOf(destination(maxPerMinute = 1_000)))) {
            _: DiscordDestination, _: NotificationMessage ->
            release.await(5, TimeUnit.SECONDS)
            NotificationResult(true)
        }
        try {
            repeat(300) { index ->
                dispatcher.enqueue(incident("LZ-$index"), NotificationKind.NEW)
            }
            assertTrue(dispatcher.pending() <= 256)
            assertTrue(dispatcher.droppedCount() > 0)
        } finally {
            release.countDown()
            dispatcher.close()
        }
    }

    @Test
    fun `message update uses stored id and reports permanent update failures`() {
        val updates = mutableListOf<String>()
        val failedUpdates = mutableListOf<String>()
        val provider = object : NotificationProvider, MessageUpdateProvider {
            override fun send(destination: DiscordDestination, message: NotificationMessage) =
                NotificationResult(true, httpStatus = 200, messageId = "message-1")

            override fun update(
                destination: DiscordDestination,
                messageId: String,
                message: NotificationMessage
            ): NotificationResult {
                if (messageId == "deleted") {
                    return NotificationResult(false, httpStatus = 404, permanent = true, error = "gone")
                }
                updates += messageId
                return NotificationResult(true, httpStatus = 200, messageId = messageId)
            }
        }
        val dispatcher = NotificationDispatcher(
            config = { config() },
            provider = provider,
            onState = { _, _ -> },
            log = { _, _ -> },
            onUpdateFailed = { incidentId, destination -> failedUpdates += "$incidentId::$destination" }
        )
        try {
            dispatcher.enqueue(incident(), NotificationKind.NEW)
            Timeouts.await { dispatcher.sentCount() == 1L }
            assertTrue(dispatcher.enqueueUpdate(incident("LZ-1"), "errors", "message-1"))
            Timeouts.await { updates.contains("message-1") }

            assertTrue(dispatcher.enqueueUpdate(incident("LZ-1"), "errors", "deleted"))
            Timeouts.await { failedUpdates.isNotEmpty() }
        } finally {
            dispatcher.close()
        }
    }
}
