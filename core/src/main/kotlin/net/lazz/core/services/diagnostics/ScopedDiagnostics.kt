package net.lazz.core.services.diagnostics

import net.lazz.api.diagnostics.DiagnosticEvent
import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.api.diagnostics.DiagnosticSnapshot
import net.lazz.api.diagnostics.DiagnosticStatistics
import net.lazz.api.diagnostics.DiagnosticStatus
import net.lazz.api.diagnostics.DiagnosticsApi
import net.lazz.api.diagnostics.HealthCheck
import net.lazz.api.diagnostics.HealthSnapshot
import net.lazz.api.diagnostics.HealthStatus
import java.time.Duration

/**
 * Module-scoped facade. Reports are forced to the owning module and every health-check
 * handle is tracked as a module resource so unload removes it automatically.
 */
class ScopedDiagnostics(
    private val delegate: DiagnosticsApi,
    private val moduleId: String,
    private val moduleVersion: String?,
    private val track: (String, AutoCloseable) -> Unit
) : DiagnosticsApi {

    override fun report(
        severity: DiagnosticSeverity,
        message: String,
        service: String?,
        operation: String?,
        throwable: Throwable?,
        attributes: Map<String, Any?>,
        moduleId: String?,
        correlationId: String?
    ): DiagnosticSnapshot = delegate.report(
        severity = severity,
        message = message,
        service = service,
        operation = operation,
        throwable = throwable,
        attributes = attributes,
        moduleId = this.moduleId,
        correlationId = correlationId
    )

    override fun reportHealth(
        service: String,
        status: HealthStatus,
        message: String?,
        attributes: Map<String, String>,
        moduleId: String?
    ) {
        delegate.reportHealth(service, status, message, attributes, this.moduleId)
    }

    override fun registerHealthCheck(
        id: String,
        interval: Duration,
        timeout: Duration,
        moduleId: String?,
        check: HealthCheck
    ): AutoCloseable {
        val handle = delegate.registerHealthCheck(id, interval, timeout, this.moduleId, check)
        track("health-check:${moduleId ?: this.moduleId}:${id.lowercase()}", handle)
        return handle
    }

    override fun incidentsForModule(moduleId: String, limit: Int): List<DiagnosticSnapshot> =
        delegate.incidentsForModule(this.moduleId, limit)

    override fun incidentsForService(service: String, limit: Int): List<DiagnosticSnapshot> =
        delegate.incidentsForService(service, limit)

    override fun incident(incidentId: String): DiagnosticSnapshot? = delegate.incident(incidentId)
    override fun acknowledge(incidentId: String, actor: String, note: String?): Boolean =
        delegate.acknowledge(incidentId, actor, note)

    override fun investigate(incidentId: String, actor: String, note: String?): Boolean =
        delegate.investigate(incidentId, actor, note)

    override fun resolve(incidentId: String, actor: String, note: String?): Boolean =
        delegate.resolve(incidentId, actor, note)

    override fun suppress(incidentId: String, actor: String, note: String?, duration: Duration?): Boolean =
        delegate.suppress(incidentId, actor, note, duration)

    override fun reopen(incidentId: String, actor: String, note: String?): Boolean =
        delegate.reopen(incidentId, actor, note)

    override fun healthForModule(moduleId: String): HealthSnapshot? =
        delegate.healthForModule(this.moduleId)

    override fun healthForService(service: String): HealthSnapshot? = delegate.healthForService(service)
    override fun moduleHealth(): List<HealthSnapshot> = delegate.moduleHealth()
    override fun serviceHealth(): List<HealthSnapshot> = delegate.serviceHealth()
    override fun statistics(): DiagnosticStatistics = delegate.statistics()
    override fun serverInfo() = delegate.serverInfo()
    override fun subscribe(listener: (DiagnosticEvent) -> Unit): AutoCloseable =
        delegate.subscribe(listener)
}

/** Fail-safe facade used when the diagnostics service is unavailable. */
class FallbackDiagnostics(
    private val log: (String, Throwable?) -> Unit,
    private val server: () -> net.lazz.api.diagnostics.DiagnosticServerInfo
) : DiagnosticsApi {

    override fun report(
        severity: DiagnosticSeverity,
        message: String,
        service: String?,
        operation: String?,
        throwable: Throwable?,
        attributes: Map<String, Any?>,
        moduleId: String?,
        correlationId: String?
    ): DiagnosticSnapshot {
        log("diagnostics unavailable; report lost: $message", throwable)
        val now = System.currentTimeMillis()
        return DiagnosticSnapshot(
            incidentId = "LZ-FALLBACK",
            shortId = "LZ-FALLBACK",
            fingerprint = "fallback",
            severity = severity,
            status = DiagnosticStatus.OPEN,
            server = server(),
            sourceType = net.lazz.api.diagnostics.DiagnosticSourceType.UNKNOWN,
            moduleId = moduleId,
            service = service,
            operation = operation,
            message = message,
            firstSeenAt = now,
            lastSeenAt = now,
            occurrences = 1,
            notificationState = "UNAVAILABLE"
        )
    }

    override fun reportHealth(
        service: String,
        status: HealthStatus,
        message: String?,
        attributes: Map<String, String>,
        moduleId: String?
    ) {
        log("diagnostics unavailable; health report lost for $service: $status", null)
    }

    override fun registerHealthCheck(
        id: String,
        interval: Duration,
        timeout: Duration,
        moduleId: String?,
        check: HealthCheck
    ): AutoCloseable = AutoCloseable { }

    override fun incidentsForModule(moduleId: String, limit: Int) = emptyList<DiagnosticSnapshot>()
    override fun incidentsForService(service: String, limit: Int) = emptyList<DiagnosticSnapshot>()
    override fun incident(incidentId: String): DiagnosticSnapshot? = null
    override fun acknowledge(incidentId: String, actor: String, note: String?): Boolean = false
    override fun investigate(incidentId: String, actor: String, note: String?): Boolean = false
    override fun resolve(incidentId: String, actor: String, note: String?): Boolean = false
    override fun suppress(incidentId: String, actor: String, note: String?, duration: Duration?): Boolean = false
    override fun reopen(incidentId: String, actor: String, note: String?): Boolean = false
    override fun healthForModule(moduleId: String): HealthSnapshot? = null
    override fun healthForService(service: String): HealthSnapshot? = null
    override fun moduleHealth() = emptyList<HealthSnapshot>()
    override fun serviceHealth() = emptyList<HealthSnapshot>()
    override fun statistics() = DiagnosticStatistics()
    override fun serverInfo() = server()
    override fun subscribe(listener: (DiagnosticEvent) -> Unit): AutoCloseable = AutoCloseable { }
}
