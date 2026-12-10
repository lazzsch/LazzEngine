package net.lazz.core.services.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class IncidentFingerprintTest {

    private fun fingerprint(message: String, type: String = "java.lang.IllegalStateException") =
        IncidentFingerprint.create(
            moduleId = "voxyholograms",
            service = "HologramRenderer",
            operation = "update",
            exceptionType = type,
            className = "DisplayHologram",
            methodName = "updateInPlace",
            message = message,
            stackTrace = listOf("net.lazz.DisplayHologram.updateInPlace(DisplayHologram.kt:247)")
        )

    @Test
    fun `variable uuids ids timestamps and numbers do not split the same incident`() {
        val first = fingerprint("Failed for player 550e8400-e29b-41d4-a716-446655440000 at 2026-12-10T10:15:30Z id=998877")
        val second = fingerprint("Failed for player 123e4567-e89b-12d3-a456-426614174000 at 2026-12-11T11:00:00Z id=112233")

        assertEquals(first, second)
    }

    @Test
    fun `semantically different messages remain distinct`() {
        assertNotEquals(
            fingerprint("Failed to update hologram"),
            fingerprint("Failed to delete hologram")
        )
    }

    @Test
    fun `http status codes are preserved semantically but volatile payloads are normalized`() {
        val normalized = IncidentFingerprint.normalizeMessage("HTTP 404 after request 123456789 for 42 items")
        assertTrue(normalized.contains("<http-code>"))
        assertFalse(normalized.contains("123456789"))
        assertFalse(normalized.contains("42"))
        assertNotEquals(fingerprint("HTTP 404 failed"), fingerprint("HTTP 500 failed"))
    }

    @Test
    fun `different exception types do not collapse`() {
        assertNotEquals(
            fingerprint("failed", "java.lang.IllegalStateException"),
            fingerprint("failed", "java.lang.IllegalArgumentException")
        )
    }
}
