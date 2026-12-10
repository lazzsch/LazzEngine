package net.lazz.core.services.diagnostics

import net.lazz.api.diagnostics.HealthCheck
import net.lazz.api.diagnostics.HealthCheckResult
import net.lazz.api.diagnostics.HealthSnapshot
import net.lazz.api.diagnostics.HealthStatus
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns active health checks and the latest health state. Checks run off the game thread,
 * have a timeout and never run concurrently with themselves.
 */
class HealthMonitor(
    private val scheduler: ScheduledExecutorService,
    private val reporter: (HealthCheckRegistration, HealthCheckResult, HealthStatus?, Throwable?) -> Unit,
    private val log: (String, Throwable?) -> Unit
) : AutoCloseable {

    private val workers = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "lazz-health-check").apply { isDaemon = true }
    }
    private val registrations = ConcurrentHashMap<String, HealthCheckRegistration>()
    private val moduleStates = ConcurrentHashMap<String, HealthSnapshot>()
    private val serviceStates = ConcurrentHashMap<String, HealthSnapshot>()
    @Volatile private var running = true

    data class HealthCheckRegistration(
        val key: String,
        val id: String,
        val moduleId: String?,
        val service: String?,
        val interval: Duration,
        val timeout: Duration,
        val check: HealthCheck,
        val running: AtomicBoolean = AtomicBoolean(false),
        @Volatile var future: ScheduledFuture<*>? = null,
        @Volatile var lastStatus: HealthStatus? = null
    )

    fun register(
        id: String,
        interval: Duration,
        timeout: Duration,
        moduleId: String?,
        service: String?,
        check: HealthCheck
    ): AutoCloseable {
        val normalizedId = id.trim().lowercase()
        require(normalizedId.matches(Regex("[a-z0-9][a-z0-9_.:-]{0,63}"))) {
            "Invalid health check id '$id'"
        }
        val intervalMs = interval.toMillis().coerceAtLeast(1_000)
        val timeoutMs = timeout.toMillis().coerceAtLeast(100)
        val key = "${moduleId ?: service ?: "core"}:$normalizedId"

        registrations.remove(key)?.future?.cancel(false)

        val registration = HealthCheckRegistration(
            key = key,
            id = normalizedId,
            moduleId = moduleId,
            service = service,
            interval = Duration.ofMillis(intervalMs),
            timeout = Duration.ofMillis(timeoutMs),
            check = check
        )
        registrations[key] = registration

        if (running) {
            registration.future = scheduler.scheduleAtFixedRate(
                { execute(registration) },
                0,
                intervalMs,
                TimeUnit.MILLISECONDS
            )
        }

        return AutoCloseable { unregister(key) }
    }

    fun unregister(key: String) {
        registrations.remove(key)?.future?.cancel(false)
    }

    fun unregisterModule(moduleId: String) {
        registrations.values
            .filter { it.moduleId.equals(moduleId, ignoreCase = true) }
            .forEach { unregister(it.key) }
        moduleStates.remove(moduleId.lowercase())
    }

    fun report(
        moduleId: String?,
        service: String?,
        status: HealthStatus,
        message: String?,
        attributes: Map<String, String>
    ) {
        val now = System.currentTimeMillis()
        if (!moduleId.isNullOrBlank()) {
            val key = moduleId.lowercase()
            val previous = moduleStates[key]
            val failures = if (status in BAD_STATES) (previous?.consecutiveFailures ?: 0) + 1 else 0
            moduleStates[key] = HealthSnapshot(
                moduleId = moduleId,
                status = status,
                message = message,
                lastCheckedAt = now,
                consecutiveFailures = failures,
                lastError = if (status in BAD_STATES) message ?: previous?.lastError else previous?.lastError,
                recoveredAt = if (status == HealthStatus.HEALTHY) now else previous?.recoveredAt,
                activeIncidents = previous?.activeIncidents ?: 0
            )
        }
        if (!service.isNullOrBlank()) {
            val key = service.lowercase()
            val previous = serviceStates[key]
            val failures = if (status in BAD_STATES) (previous?.consecutiveFailures ?: 0) + 1 else 0
            serviceStates[key] = HealthSnapshot(
                moduleId = moduleId,
                service = service,
                status = status,
                message = message,
                lastCheckedAt = now,
                consecutiveFailures = failures,
                lastError = if (status in BAD_STATES) message ?: previous?.lastError else previous?.lastError,
                recoveredAt = if (status == HealthStatus.HEALTHY) now else previous?.recoveredAt,
                activeIncidents = previous?.activeIncidents ?: 0
            )
        }
    }

    fun updateModuleIncidentCount(moduleId: String, activeIncidents: Int) {
        val key = moduleId.lowercase()
        val previous = moduleStates[key] ?: return
        val status = if (previous.status in FIXED_STATES) {
            previous.status
        } else if (activeIncidents > 0) {
            HealthStatus.DEGRADED
        } else {
            HealthStatus.HEALTHY
        }
        moduleStates[key] = previous.copy(activeIncidents = activeIncidents, status = status)
    }

    fun updateServiceIncidentCount(service: String, activeIncidents: Int) {
        val key = service.lowercase()
        val previous = serviceStates[key] ?: return
        val status = if (previous.status in FIXED_STATES) {
            previous.status
        } else if (activeIncidents > 0) {
            HealthStatus.DEGRADED
        } else {
            HealthStatus.HEALTHY
        }
        serviceStates[key] = previous.copy(activeIncidents = activeIncidents, status = status)
    }

    fun healthForModule(moduleId: String): HealthSnapshot? = moduleStates[moduleId.lowercase()]

    fun healthForService(service: String): HealthSnapshot? = serviceStates[service.lowercase()]

    fun modules(): List<HealthSnapshot> = moduleStates.values.sortedBy { it.moduleId.orEmpty() }

    fun services(): List<HealthSnapshot> = serviceStates.values.sortedBy { it.service.orEmpty() }

    private fun execute(registration: HealthCheckRegistration) {
        if (!running) return
        if (!registration.running.compareAndSet(false, true)) return

        try {
            val future = workers.submit<HealthCheckResult> { registration.check.check() }
            val result = try {
                future.get(registration.timeout.toMillis(), TimeUnit.MILLISECONDS)
            } catch (timeout: TimeoutException) {
                future.cancel(true)
                HealthCheckResult.failed("Health check timed out after ${registration.timeout.toMillis()}ms")
            } catch (failure: Throwable) {
                val cause = failure.cause ?: failure
                HealthCheckResult.failed(cause.message ?: cause.javaClass.simpleName)
            }

            val previous = registration.lastStatus
            registration.lastStatus = result.status
            reporter(registration, result, previous, null)
        } catch (failure: Throwable) {
            log("Health check '${registration.id}' failed unexpectedly", failure)
        } finally {
            registration.running.set(false)
        }
    }

    override fun close() {
        running = false
        registrations.values.forEach { it.future?.cancel(false) }
        registrations.clear()
        scheduler.shutdownNow()
        workers.shutdownNow()
    }

    private companion object {
        val BAD_STATES = setOf(
            HealthStatus.DEGRADED,
            HealthStatus.UNHEALTHY,
            HealthStatus.FAILED
        )
        val FIXED_STATES = setOf(
            HealthStatus.FAILED,
            HealthStatus.DISABLED,
            HealthStatus.STARTING,
            HealthStatus.STOPPING,
            HealthStatus.UNKNOWN
        )
    }
}
