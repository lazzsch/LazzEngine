package net.lazz.core.services.diagnostics

import com.sun.net.httpserver.HttpServer
import net.lazz.api.diagnostics.DiagnosticServerInfo
import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.api.diagnostics.DiagnosticSnapshot
import net.lazz.api.diagnostics.DiagnosticSourceType
import net.lazz.api.diagnostics.DiagnosticStatus
import net.lazz.api.diagnostics.ServerEnvironment
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DiscordWebhookProviderTest {

    private val servers = mutableListOf<HttpServer>()

    @AfterTest
    fun stop() {
        servers.forEach { it.stop(0) }
    }

    private fun server(status: Int, body: String): Pair<HttpServer, AtomicReference<String>> {
        val captured = AtomicReference("")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/webhook") { exchange ->
            captured.set(exchange.requestBody.readBytes().toString(Charsets.UTF_8))
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        servers += server
        return server to captured
    }

    private fun destination(port: Int) = DiscordDestination(
        id = "test",
        enabled = true,
        webhookEnv = null,
        webhookUrl = "http://127.0.0.1:$port/webhook",
        severities = setOf(DiagnosticSeverity.ERROR, DiagnosticSeverity.CRITICAL),
        minimumIntervalSeconds = 0,
        maximumMessagesPerMinute = 10,
        includeModules = emptySet(),
        excludeModules = emptySet(),
        includeServices = emptySet(),
        excludeServices = emptySet(),
        language = null
    )

    private fun incident() = DiagnosticSnapshot(
        incidentId = "LZ-1",
        shortId = "LZ-000001",
        fingerprint = "fp",
        severity = DiagnosticSeverity.CRITICAL,
        status = DiagnosticStatus.OPEN,
        server = DiagnosticServerInfo("test", "Test", environment = ServerEnvironment.TESTING),
        sourceType = DiagnosticSourceType.MODULE,
        moduleId = "demo",
        moduleVersion = "1.0.0",
        service = "Renderer",
        operation = "draw",
        exceptionType = "java.lang.IllegalStateException",
        message = "failure token=secret",
        className = "Demo",
        methodName = "draw",
        fileName = "Demo.kt",
        lineNumber = 10,
        firstSeenAt = 1,
        lastSeenAt = 2,
        occurrences = 12
    )

    @Test
    fun `successful response captures a structured embed with no mentions`() {
        val (http, captured) = server(200, "{\"id\":\"123\"}")
        val provider = DiscordWebhookProvider("Lazz", "") { }
        val result = provider.send(destination(http.address.port), NotificationMessage(NotificationKind.NEW, incident(), "CRITICAL - LZ-000001"))

        assertTrue(result.success)
        assertEquals(200, result.httpStatus)
        assertEquals("123", result.messageId)
        assertTrue(captured.get().contains("\"embeds\""))
        assertTrue(captured.get().contains("\"allowed_mentions\""))
        assertFalse(captured.get().contains("secret"))
    }

    @Test
    fun `http 429 returns retry-after`() {
        val (http, _) = server(429, "{\"retry_after\":1.25}")
        val result = DiscordWebhookProvider("Lazz", "") { }
            .send(destination(http.address.port), NotificationMessage(NotificationKind.NEW, incident(), "critical"))

        assertFalse(result.success)
        assertEquals(429, result.httpStatus)
        assertEquals(1250, result.retryAfterMillis)
    }

    @Test
    fun `webhook message update uses PATCH and returns the original message id`() {
        val (http, captured) = server(200, "{\"id\":\"123\"}")
        val provider = DiscordWebhookProvider("Lazz", "") { }
        val result = provider.update(
            destination(http.address.port),
            "123",
            NotificationMessage(NotificationKind.UPDATE, incident(), "Updated")
        )

        assertTrue(result.success)
        assertEquals(200, result.httpStatus)
        assertEquals("123", result.messageId)
        assertTrue(captured.get().contains("\"embeds\""))
    }

    @Test
    fun `401 403 and 404 are permanent failures`() {
        listOf(401, 403, 404).forEach { status ->
            val (http, _) = server(status, "{}")
            val result = DiscordWebhookProvider("Lazz", "") { }
                .send(destination(http.address.port), NotificationMessage(NotificationKind.NEW, incident(), "critical"))
            assertFalse(result.success)
            assertTrue(result.permanent)
            assertEquals(status, result.httpStatus)
        }
    }

    @Test
    fun `5xx is retryable and network failure is isolated`() {
        val (http, _) = server(500, "{}")
        val retryable = DiscordWebhookProvider("Lazz", "") { }
            .send(destination(http.address.port), NotificationMessage(NotificationKind.NEW, incident(), "critical"))
        assertFalse(retryable.success)
        assertFalse(retryable.permanent)

        val network = DiscordWebhookProvider("Lazz", "") { }
            .send(destination(1), NotificationMessage(NotificationKind.NEW, incident(), "critical"))
        assertFalse(network.success)
        assertTrue(network.error?.contains("request failed") == true)
    }
}
