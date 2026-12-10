package net.lazz.core.services.diagnostics

import net.lazz.api.diagnostics.DiagnosticServerInfo
import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.api.diagnostics.DiagnosticSnapshot
import net.lazz.api.diagnostics.DiagnosticSourceType
import net.lazz.api.diagnostics.DiagnosticStatus
import net.lazz.api.diagnostics.HealthStatus

/** Internal capture context. Never exposed through the public API. */
data class IncidentContext(
    val sourceType: DiagnosticSourceType,
    val moduleId: String? = null,
    val moduleVersion: String? = null,
    val service: String? = null,
    val operation: String? = null,
    val category: String? = null,
    val correlationId: String? = null
)

data class StatusChange(
    val actor: String,
    val at: Long,
    val reason: String?,
    val from: DiagnosticStatus,
    val to: DiagnosticStatus
)

data class IncidentRecord(
    val incidentId: String,
    val shortId: String,
    val fingerprint: String,
    val severity: DiagnosticSeverity,
    val status: DiagnosticStatus,
    val server: DiagnosticServerInfo,
    val sourceType: DiagnosticSourceType,
    val moduleId: String?,
    val moduleVersion: String?,
    val service: String?,
    val operation: String?,
    val category: String?,
    val exceptionType: String?,
    val message: String,
    val className: String?,
    val methodName: String?,
    val fileName: String?,
    val lineNumber: Int?,
    val stackTrace: String?,
    val causeChain: List<String>,
    val suppressed: List<String>,
    val thread: String?,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
    val occurrences: Long,
    val attributes: Map<String, String>,
    val correlationId: String?,
    val notificationState: String,
    val now: Long,
    val acknowledgedBy: String? = null,
    val resolvedBy: String? = null,
    val notes: String? = null,
    val statusHistory: List<StatusChange> = emptyList(),
    val notificationRefs: Map<String, String> = emptyMap()
) {
    fun toSnapshot(): DiagnosticSnapshot = DiagnosticSnapshot(
        incidentId = incidentId,
        shortId = shortId,
        fingerprint = fingerprint,
        severity = severity,
        status = status,
        server = server,
        sourceType = sourceType,
        moduleId = moduleId,
        moduleVersion = moduleVersion,
        service = service,
        operation = operation,
        exceptionType = exceptionType,
        message = message,
        className = className,
        methodName = methodName,
        fileName = fileName,
        lineNumber = lineNumber,
        stackTrace = stackTrace,
        causeChain = causeChain,
        suppressed = suppressed,
        thread = thread,
        firstSeenAt = firstSeenAt,
        lastSeenAt = lastSeenAt,
        occurrences = occurrences,
        attributes = attributes,
        correlationId = correlationId,
        notificationState = notificationState,
        acknowledgedBy = acknowledgedBy,
        resolvedBy = resolvedBy,
        notes = notes
    )

    fun withNotificationState(state: String): IncidentRecord = copy(notificationState = state)
}

object IncidentClassifier {

    fun defaultSeverity(category: String?): DiagnosticSeverity {
        return when (category?.lowercase()) {
            "core-startup", "core-shutdown", "service-load", "service-start",
            "module-load", "persistence", "corruption", "critical-dependency" -> DiagnosticSeverity.CRITICAL

            "module-enable", "module-disable", "module-unload", "module-reload",
            "command", "task", "event", "callback", "provider", "smartinventory",
            "service-disable", "service-reload", "configuration" -> DiagnosticSeverity.ERROR

            "optional-dependency", "fallback", "timeout", "degraded", "external" -> DiagnosticSeverity.WARNING

            "recovery", "lifecycle", "configuration-loaded" -> DiagnosticSeverity.INFO

            else -> DiagnosticSeverity.ERROR
        }
    }

    fun healthForFailures(consecutiveFailures: Int, threshold: Int, lifecycleFailed: Boolean): HealthStatus {
        if (lifecycleFailed) return HealthStatus.FAILED
        return when {
            consecutiveFailures <= 0 -> HealthStatus.HEALTHY
            consecutiveFailures >= threshold -> HealthStatus.UNHEALTHY
            else -> HealthStatus.DEGRADED
        }
    }
}
