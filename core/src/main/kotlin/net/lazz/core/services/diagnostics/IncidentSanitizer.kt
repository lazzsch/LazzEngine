package net.lazz.core.services.diagnostics

import java.util.Locale

/**
 * Best-effort sanitization for incident data before local persistence or external
 * delivery. It intentionally errs on the side of masking; it cannot prove that an
 * arbitrary string contains no secret.
 */
object IncidentSanitizer {

    private const val MAX_MESSAGE = 4_000
    private const val MAX_STACK_LINE = 600
    private const val MAX_ATTRIBUTE_VALUE = 1_000
    private const val MAX_ATTRIBUTES = 24

    private val webhook = Regex("""https://(?:ptb\.|canary\.)?discord(?:app)?\.com/api/webhooks/[^\s]+""", RegexOption.IGNORE_CASE)
    private val authorization = Regex("""(?i)\b(authorization\s*[:=]\s*)(bearer\s+)?[^\s,;]+""")
    private val bearer = Regex("""(?i)\bbearer\s+[A-Za-z0-9._~+/=-]{8,}""")
    private val secretPair = Regex(
        """(?i)\b(password|passwd|pwd|token|secret|api[_-]?key|access[_-]?key|private[_-]?key|client[_-]?secret|webhook)\b\s*[:=]\s*("[^"]*"|'[^']*'|[^\s,;&]+)"""
    )
    private val connectionString = Regex("""(?i)\b(mongodb(?:\+srv)?|mysql|postgres(?:ql)?|redis|jdbc:[a-z0-9]+)://[^\s"']+""")
    private val urlCredentials = Regex("""(?i)(https?://)[^\s/@:]+:[^\s/@]+@""")
    private val querySecret = Regex("""(?i)([?&](?:token|key|secret|password|access_token|api_key)=)[^&\s]+""")
    private val commonToken = Regex("""\b(?:sk|pk|ghp|gho|ghu|ghs|xox[baprs])[-_][A-Za-z0-9_-]{10,}\b""")
    private val awsKey = Regex("""\b(?:AKIA|ASIA)[A-Z0-9]{12,}\b""")
    private val jwt = Regex("""\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\b""")
    private val privateKey = Regex("""-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z ]*PRIVATE KEY-----""")
    private val email = Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")
    private val ipv4 = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")
    private val windowsUserPath = Regex("""(?i)([A-Z]:\\Users\\)[^\\\s"']+""")
    private val unixHomePath = Regex("""(?i)(/home/)[^/\s"']+""")

    fun sanitizeMessage(value: String?): String {
        if (value.isNullOrBlank()) return ""
        var text = cleanup(value)
        text = webhook.replace(text, "https://discord.com/api/webhooks/***")
        text = privateKey.replace(text, "<private-key>")
        text = authorization.replace(text, "$1***")
        text = bearer.replace(text, "Bearer ***")
        text = secretPair.replace(text) { match ->
            "${match.groupValues[1]}=***"
        }
        text = connectionString.replace(text) { match ->
            val scheme = match.value.substringBefore("://")
            "$scheme://***"
        }
        text = urlCredentials.replace(text, "$1***@")
        text = querySecret.replace(text, "$1***")
        text = commonToken.replace(text, "***")
        text = awsKey.replace(text, "***")
        text = jwt.replace(text, "***")
        text = email.replace(text, "<email>")
        text = ipv4.replace(text, "<ip>")
        text = windowsUserPath.replace(text, "$1***")
        text = unixHomePath.replace(text, "$1***")
        text = neutralizeMentions(text)
        return text.take(MAX_MESSAGE)
    }

    fun sanitizeStack(value: String?): String? {
        if (value.isNullOrBlank()) return null
        return value.lineSequence()
            .take(80)
            .joinToString("\n") { line ->
                sanitizeMessage(line.take(MAX_STACK_LINE))
            }
            .take(24_000)
    }

    fun sanitizeAttributes(values: Map<String, Any?>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        values.entries.take(MAX_ATTRIBUTES).forEach { (key, value) ->
            val safeKey = sanitizeMessage(key).take(80).ifBlank { "attribute" }
            val safeValue = sanitizeMessage(value?.toString() ?: "null")
                .take(MAX_ATTRIBUTE_VALUE)
            result[safeKey] = safeValue
        }
        return result
    }

    fun sanitizeIdentifier(value: String?): String? {
        return value?.let { sanitizeMessage(it).take(200).ifBlank { null } }
    }

    fun safeWebhookSource(url: String?): String {
        if (url.isNullOrBlank()) return "unconfigured"
        return runCatching {
            val uri = java.net.URI(url)
            "${uri.host}${uri.path?.substringBeforeLast('/')?.let { "/$it" } ?: ""}/***"
        }.getOrDefault("***")
    }

    private fun cleanup(value: String): String {
        return value
            .replace('\u0000', ' ')
            .filter { it == '\n' || it == '\t' || it.code >= 32 }
            .replace(Regex("[\\t ]+"), " ")
    }

    private fun neutralizeMentions(value: String): String {
        var text = value
        listOf("@everyone", "@here").forEach { mention ->
            text = Regex(Regex.escape(mention), RegexOption.IGNORE_CASE).replace(text) {
                "@\u200b${mention.drop(1)}"
            }
        }
        return text
    }
}
