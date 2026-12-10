package net.lazz.api.diagnostics

import java.time.Duration

/** Severity assigned to a diagnostic incident. */
enum class DiagnosticSeverity {
    DEBUG,
    INFO,
    WARNING,
    ERROR,
    CRITICAL
}

/** Administrative lifecycle of an incident. Operational health is tracked separately. */
enum class DiagnosticStatus {
    OPEN,
    ACKNOWLEDGED,
    INVESTIGATING,
    RESOLVED,
    SUPPRESSED
}

/** Component family that produced an incident. */
enum class DiagnosticSourceType {
    CORE,
    SERVICE,
    MODULE,
    INTEGRATION,
    EXTERNAL,
    UNKNOWN
}

/** Current operational condition of a module, service or integration. */
enum class HealthStatus {
    HEALTHY,
    DEGRADED,
    UNHEALTHY,
    FAILED,
    STARTING,
    STOPPING,
    DISABLED,
    UNKNOWN
}

/** Explicit diagnostics environment, independent from the build production guard. */
enum class ServerEnvironment {
    DEVELOPMENT,
    TESTING,
    STAGING,
    PRODUCTION
}

/** Stable server identity embedded in incidents, exports and notifications. */
data class DiagnosticServerInfo(
    val id: String,
    val name: String,
    val network: String? = null,
    val environment: ServerEnvironment = ServerEnvironment.DEVELOPMENT,
    val region: String? = null,
    val instanceId: String? = null,
    val description: String? = null
)

/**
 * Immutable, sanitized view of one grouped incident. No Core implementation types are
 * exposed and no mutable collection is shared with the engine.
 */
data class DiagnosticSnapshot(
    val incidentId: String,
    val shortId: String,
    val fingerprint: String,
    val severity: DiagnosticSeverity,
    val status: DiagnosticStatus,
    val server: DiagnosticServerInfo,
    val sourceType: DiagnosticSourceType,
    val moduleId: String? = null,
    val moduleVersion: String? = null,
    val service: String? = null,
    val operation: String? = null,
    val exceptionType: String? = null,
    val message: String,
    val className: String? = null,
    val methodName: String? = null,
    val fileName: String? = null,
    val lineNumber: Int? = null,
    val stackTrace: String? = null,
    val causeChain: List<String> = emptyList(),
    val suppressed: List<String> = emptyList(),
    val thread: String? = null,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
    val occurrences: Long,
    val attributes: Map<String, String> = emptyMap(),
    val correlationId: String? = null,
    val notificationState: String = "PENDING",
    val acknowledgedBy: String? = null,
    val resolvedBy: String? = null,
    val notes: String? = null
)

/** Public health view for menus, commands and notifications. */
data class HealthSnapshot(
    val moduleId: String? = null,
    val service: String? = null,
    val status: HealthStatus,
    val message: String? = null,
    val lastCheckedAt: Long = System.currentTimeMillis(),
    val consecutiveFailures: Int = 0,
    val lastError: String? = null,
    val recoveredAt: Long? = null,
    val activeIncidents: Int = 0
)

/** Aggregated counters used by the main menu and the diagnostics overview. */
data class DiagnosticStatistics(
    val totalIncidents: Int = 0,
    val openIncidents: Int = 0,
    val criticalIncidents: Int = 0,
    val errorIncidents: Int = 0,
    val warningIncidents: Int = 0,
    val resolvedIncidents: Int = 0,
    val suppressedIncidents: Int = 0,
    val degradedModules: Int = 0,
    val unavailableServices: Int = 0,
    val pendingNotifications: Int = 0,
    val droppedNotifications: Long = 0
)

/** Result returned by a registered active health check. */
data class HealthCheckResult(
    val status: HealthStatus,
    val message: String? = null,
    val attributes: Map<String, String> = emptyMap()
) {
    companion object {
        fun healthy(message: String? = null): HealthCheckResult =
            HealthCheckResult(HealthStatus.HEALTHY, message)

        fun degraded(message: String? = null): HealthCheckResult =
            HealthCheckResult(HealthStatus.DEGRADED, message)

        fun unhealthy(message: String? = null): HealthCheckResult =
            HealthCheckResult(HealthStatus.UNHEALTHY, message)

        fun failed(message: String? = null): HealthCheckResult =
            HealthCheckResult(HealthStatus.FAILED, message)
    }
}

fun interface HealthCheck {
    fun check(): HealthCheckResult
}

/** Immutable event delivered to module subscribers. */
data class DiagnosticEvent(
    val type: Type,
    val incident: DiagnosticSnapshot? = null,
    val health: HealthSnapshot? = null,
    val previousStatus: DiagnosticStatus? = null,
    val previousSeverity: DiagnosticSeverity? = null
) {
    enum class Type {
        CREATED,
        UPDATED,
        SEVERITY_CHANGED,
        STATUS_CHANGED,
        RESOLVED,
        HEALTH_CHANGED
    }
}

/**
 * Public diagnostics and health contract. Native Core services remain separate; this
 * interface only exposes sanitized snapshots and lifecycle-safe operations.
 *
 * When obtained from [net.lazz.api.module.ModuleContext.diagnostics], the engine scopes
 * reports to the owning module automatically. Implementations must still treat
 * [moduleId] as untrusted input.
 */
interface DiagnosticsApi {
    fun report(
        severity: DiagnosticSeverity,
        message: String,
        service: String? = null,
        operation: String? = null,
        throwable: Throwable? = null,
        attributes: Map<String, Any?> = emptyMap(),
        moduleId: String? = null,
        correlationId: String? = null
    ): DiagnosticSnapshot

    fun info(
        message: String,
        service: String? = null,
        operation: String? = null,
        attributes: Map<String, Any?> = emptyMap()
    ): DiagnosticSnapshot = report(DiagnosticSeverity.INFO, message, service, operation, null, attributes)

    fun warning(
        message: String,
        service: String? = null,
        operation: String? = null,
        throwable: Throwable? = null,
        attributes: Map<String, Any?> = emptyMap()
    ): DiagnosticSnapshot = report(DiagnosticSeverity.WARNING, message, service, operation, throwable, attributes)

    fun error(
        message: String,
        service: String? = null,
        operation: String? = null,
        throwable: Throwable? = null,
        attributes: Map<String, Any?> = emptyMap()
    ): DiagnosticSnapshot = report(DiagnosticSeverity.ERROR, message, service, operation, throwable, attributes)

    fun critical(
        message: String,
        service: String? = null,
        operation: String? = null,
        throwable: Throwable? = null,
        attributes: Map<String, Any?> = emptyMap()
    ): DiagnosticSnapshot = report(DiagnosticSeverity.CRITICAL, message, service, operation, throwable, attributes)

    fun reportHealth(
        service: String,
        status: HealthStatus,
        message: String? = null,
        attributes: Map<String, String> = emptyMap(),
        moduleId: String? = null
    )

    /** Registers an active check. Closing the handle removes it (module unload does this). */
    fun registerHealthCheck(
        id: String,
        interval: Duration,
        timeout: Duration = Duration.ofSeconds(5),
        moduleId: String? = null,
        check: HealthCheck
    ): AutoCloseable

    fun incidentsForModule(moduleId: String, limit: Int = 100): List<DiagnosticSnapshot>

    fun incidentsForService(service: String, limit: Int = 100): List<DiagnosticSnapshot>

    fun incident(incidentId: String): DiagnosticSnapshot?

    fun acknowledge(incidentId: String, actor: String, note: String? = null): Boolean

    fun investigate(incidentId: String, actor: String, note: String? = null): Boolean

    fun resolve(incidentId: String, actor: String, note: String? = null): Boolean

    fun suppress(
        incidentId: String,
        actor: String,
        note: String? = null,
        duration: Duration? = null
    ): Boolean

    fun reopen(incidentId: String, actor: String, note: String? = null): Boolean

    fun healthForModule(moduleId: String): HealthSnapshot?

    fun healthForService(service: String): HealthSnapshot?

    fun moduleHealth(): List<HealthSnapshot>

    fun serviceHealth(): List<HealthSnapshot>

    fun statistics(): DiagnosticStatistics

    fun serverInfo(): DiagnosticServerInfo

    /** Subscribes to sanitized incident events. The subscription is removed on close. */
    fun subscribe(listener: (DiagnosticEvent) -> Unit): AutoCloseable
}
