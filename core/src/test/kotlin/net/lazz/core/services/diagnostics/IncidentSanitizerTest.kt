package net.lazz.core.services.diagnostics

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IncidentSanitizerTest {

    @Test
    fun `webhooks tokens passwords and connection strings are masked`() {
        val raw = """
            Authorization: Bearer abcdefghijklmnop
            webhook=https://discord.com/api/webhooks/123456/very-secret-token
            password=hunter2 token=abc123 api_key=key-999
            mongodb://user:pass@db.local:27017/lazz
        """.trimIndent()

        val sanitized = IncidentSanitizer.sanitizeMessage(raw)

        assertFalse(sanitized.contains("abcdefghijklmnop"))
        assertFalse(sanitized.contains("very-secret-token"))
        assertFalse(sanitized.contains("hunter2"))
        assertFalse(sanitized.contains("abc123"))
        assertFalse(sanitized.contains("key-999"))
        assertFalse(sanitized.contains("user:pass"))
        assertTrue(sanitized.contains("***"))
    }

    @Test
    fun `player IPs emails and local home paths are masked`() {
        val sanitized = IncidentSanitizer.sanitizeMessage(
            "player=192.168.1.25 mail=admin@example.com path=C:\\Users\\Lazz\\server\\logs"
        )

        assertFalse(sanitized.contains("192.168.1.25"))
        assertFalse(sanitized.contains("admin@example.com"))
        assertFalse(sanitized.contains("Lazz"))
        assertTrue(sanitized.contains("<ip>"))
        assertTrue(sanitized.contains("<email>"))
    }

    @Test
    fun `mentions are neutralized and long content is bounded`() {
        val sanitized = IncidentSanitizer.sanitizeMessage("@everyone @here " + "x".repeat(10_000))

        assertFalse(sanitized.contains("@everyone"))
        assertFalse(sanitized.contains("@here"))
        assertTrue(sanitized.length <= 4_000)
    }

    @Test
    fun `stack and attributes are bounded and sanitized`() {
        val stack = (1..200).joinToString("\n") { "line $it token=secret-$it" }
        val sanitized = IncidentSanitizer.sanitizeStack(stack)
        assertTrue(sanitized != null)
        assertTrue(sanitized!!.lines().size <= 80)
        assertFalse(sanitized.contains("secret-1"))

        val attributes = (1..100).associate { "key$it" to "value token=abc$it" }
        val safe = IncidentSanitizer.sanitizeAttributes(attributes)
        assertTrue(safe.size <= 24)
        assertTrue(safe.values.none { it.contains("abc1") })
    }

    @Test
    fun `unconventional tokens urls and private keys are masked`() {
        val raw = """
            sk-live_abcdefghijklmnop
            ghp_abcdefghijklmnopqrstuv
            AKIAABCDEFGHIJKLMNOP
            eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signature123
            https://user:password@db.example.com/path
            https://api.example.com/data?token=supersecret&safe=1
            -----BEGIN RSA PRIVATE KEY-----
            MIIEowIBAAKCAQEA...
            -----END RSA PRIVATE KEY-----
        """.trimIndent()

        val sanitized = IncidentSanitizer.sanitizeMessage(raw)

        listOf(
            "sk-live_abcdefghijklmnop",
            "ghp_abcdefghijklmnopqrstuv",
            "AKIAABCDEFGHIJKLMNOP",
            "eyJhbGciOiJIUzI1NiJ9",
            "user:password",
            "supersecret",
            "MIIEowIBAAKCAQEA"
        ).forEach { secret ->
            assertFalse(sanitized.contains(secret), "Leaked: $secret\n$sanitized")
        }
    }
}
