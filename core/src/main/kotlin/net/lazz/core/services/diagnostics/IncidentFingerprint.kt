package net.lazz.core.services.diagnostics

import java.security.MessageDigest
import java.util.Locale

/**
 * Builds stable fingerprints for grouped incidents. Variable values (UUIDs, ids,
 * timestamps, numbers, quoted payloads) are normalized so recurring failures collapse
 * into one incident, while module/service/operation/exception/message semantics remain
 * part of the key.
 */
object IncidentFingerprint {

    private val uuid = Regex("(?i)\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b")
    private val hexId = Regex("(?i)\\b[0-9a-f]{12,}\\b")
    private val quoted = Regex("\"[^\"]{0,256}\"|'[^']{0,256}'")
    private val timestamp = Regex("\\b\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?Z?\\b")
    private val semanticCode = Regex("""(?i)\b(http(?: status)?|status|code)\s*[:=]?\s*(\d{3})\b""")
    private val number = Regex("(?<![A-Za-z])\\d+(?![A-Za-z])")

    fun create(
        moduleId: String?,
        service: String?,
        operation: String?,
        exceptionType: String?,
        className: String?,
        methodName: String?,
        message: String,
        stackTrace: List<String>
    ): String {
        val frameKey = stackTrace.asSequence()
            .filterNot { it.contains("java.base/") || it.contains("kotlin.") }
            .take(6)
            .map { frame ->
                frame.substringBefore("(")
                    .substringBefore(":")
                    .trim()
            }
            .filter { it.isNotBlank() }
            .joinToString("|")

        val normalizedMessage = normalizeMessage(message)
        val semanticCodes = semanticCode.findAll(message)
            .map { it.groupValues[2] }
            .toList()
            .joinToString(",")
        val raw = listOf(
            moduleId.orEmpty().lowercase(Locale.ROOT),
            service.orEmpty().lowercase(Locale.ROOT),
            operation.orEmpty().lowercase(Locale.ROOT),
            exceptionType.orEmpty(),
            className.orEmpty(),
            methodName.orEmpty(),
            normalizedMessage,
            semanticCodes,
            frameKey
        ).joinToString("\u0001")

        return sha256(raw)
    }

    fun normalizeMessage(message: String): String {
        var value = message
        value = timestamp.replace(value, "<timestamp>")
        value = uuid.replace(value, "<uuid>")
        value = quoted.replace(value, "<value>")
        value = hexId.replace(value, "<hex>")
        value = semanticCode.replace(value, "<http-code>")
        value = number.replace(value, "<n>")
        return value.replace(Regex("\\s+"), " ").trim().take(512)
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
