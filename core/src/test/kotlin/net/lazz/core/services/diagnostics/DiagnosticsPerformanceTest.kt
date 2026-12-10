package net.lazz.core.services.diagnostics

import kotlin.test.Test
import kotlin.test.assertTrue

class DiagnosticsPerformanceTest {

    private val stack = (1..20).map { "net.lazz.demo.Renderer.draw(Renderer.kt:$it)" }

    @Test
    fun `ten thousand fingerprints stay within a safe budget`() {
        val start = System.nanoTime()
        repeat(10_000) { index ->
            IncidentFingerprint.create(
                moduleId = "voxyholograms",
                service = "Renderer",
                operation = "draw",
                exceptionType = "java.lang.IllegalStateException",
                className = "Renderer",
                methodName = "draw",
                message = "Failed for player 550e8400-e29b-41d4-a716-44665544${index.toString().padStart(4, '0')} request=$index",
                stackTrace = stack
            )
        }
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        println("DIAG_BENCH fingerprints_10000=${elapsedMs}ms")
        assertTrue(elapsedMs < 10_000, "Fingerprint budget exceeded: ${elapsedMs}ms")
    }

    @Test
    fun `ten thousand sanitizations stay within a safe budget`() {
        val raw = "password=hunter2 token=abc123 player=192.168.1.2 " +
            "https://discord.com/api/webhooks/123/secret path=C:\\Users\\Lazz\\server " +
            "message with 123456789 and 550e8400-e29b-41d4-a716-446655440000"
        val start = System.nanoTime()
        repeat(10_000) {
            IncidentSanitizer.sanitizeMessage(raw)
        }
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        println("DIAG_BENCH sanitize_10000=${elapsedMs}ms")
        assertTrue(elapsedMs < 10_000, "Sanitizer budget exceeded: ${elapsedMs}ms")
    }
}
