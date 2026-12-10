package net.lazz.core.services.diagnostics

import net.lazz.api.diagnostics.DiagnosticEvent
import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.api.diagnostics.DiagnosticSnapshot
import net.lazz.api.diagnostics.DiagnosticSourceType
import net.lazz.api.diagnostics.DiagnosticStatistics
import net.lazz.api.diagnostics.DiagnosticStatus
import net.lazz.api.diagnostics.DiagnosticsApi
import net.lazz.api.diagnostics.HealthCheck
import net.lazz.api.diagnostics.HealthCheckResult
import net.lazz.api.diagnostics.HealthSnapshot
import net.lazz.api.diagnostics.HealthStatus
import net.lazz.core.Core
import net.lazz.core.annotation.OnDisable
import net.lazz.core.annotation.OnEnable
import net.lazz.core.annotation.OnLoad
import net.lazz.core.annotation.Service
import net.lazz.core.services.module.ModuleService
import java.io.File
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Native diagnostics hub: capture, grouping, sanitization, persistence, health tracking,
 * administration and notification dispatch. All entry points are fail-safe; a failure in
 * diagnostics is logged through the plain server logger and never recurses into itself.
 */
@Service
class DiagnosticsService(val plugin: Core) : DiagnosticsApi {

    enum class Sort {
        RECENT,
        OLDEST,
        SEVERITY,
        OCCURRENCES
    }

    @Volatile
    var config: DiagnosticsConfig = DiagnosticsConfig(
        server = net.lazz.api.diagnostics.DiagnosticServerInfo(
            id = "lazz-local",
            name = "lazz-local",
            environment = net.lazz.api.diagnostics.ServerEnvironment.DEVELOPMENT
        )
    )
        private set

    private val incidents = ConcurrentHashMap<String, IncidentRecord>()
    private val fingerprintToIncident = ConcurrentHashMap<String, String>()
    private val subscribers = CopyOnWriteArrayList<(DiagnosticEvent) -> Unit>()
    private val lastPersistAt = ConcurrentHashMap<String, Long>()
    private val lastSummaryAt = ConcurrentHashMap<String, Long>()
    private val lastDiscordUpdateAt = ConcurrentHashMap<String, Long>()
    private val moduleActiveCounts = ConcurrentHashMap<String, AtomicInteger>()
    private val serviceActiveCounts = ConcurrentHashMap<String, AtomicInteger>()
    private val suppressUntil = ConcurrentHashMap<String, Long>()
    private val sequence = AtomicLong(0)
    private val started = AtomicBoolean(false)
    private val menuRefreshScheduled = AtomicBoolean(false)
    private val context = ThreadLocal<IncidentContext?>()

    private var repository: IncidentRepository? = null
    private var dispatcher: NotificationDispatcher? = null
    private var healthMonitor: HealthMonitor? = null
    private var inGameNotifications: InGameNotifications? = null
    private val scheduler = Executors.newScheduledThreadPool(2) { runnable ->
        Thread(runnable, "lazz-diagnostics").apply { isDaemon = true }
    }
    private val persistenceLoader = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "lazz-diagnostics-load").apply { isDaemon = true }
    }

    // ================= LIFECYCLE =================

    @OnLoad
    fun onLoad() {
        config = runCatching { DiagnosticsConfig.load(plugin) }
            .onFailure { log("Could not load diagnostics.yml; using safe defaults", it) }
            .getOrElse {
                DiagnosticsConfig(
                    server = net.lazz.api.diagnostics.DiagnosticServerInfo(
                        id = "lazz-local",
                        name = "lazz-local",
                        environment = net.lazz.api.diagnostics.ServerEnvironment.DEVELOPMENT
                    )
                )
            }

        if (config.storageEnabled) {
            repository = IncidentRepository(
                directory = File(plugin.dataFolder, "diagnostics/incidents"),
                retentionDays = config.retentionDays,
                maximumIncidents = config.maximumIncidents,
                log = ::log
            )
        }
        plugin.logger.info("[Diagnostics] Configured server ${config.server.id} (${config.server.environment})")
    }

    @OnEnable
    fun onEnable() {
        if (!started.compareAndSet(false, true)) return
        if (!config.enabled) {
            plugin.logger.info("[Diagnostics] Disabled by configuration.")
            return
        }

        healthMonitor = HealthMonitor(
            scheduler = scheduler,
            reporter = ::handleHealthCheck,
            log = ::log
        )

        dispatcher = NotificationDispatcher(
            config = { config },
            provider = DiscordWebhookProvider(config.discordUsername, config.discordAvatarUrl) { message ->
                log(message, null)
            },
            onState = ::onNotificationState,
            log = ::log,
            onSent = ::onDiscordSent,
            onUpdateFailed = ::onDiscordUpdateFailed
        )

        inGameNotifications = InGameNotifications(this) { config.inGame }

        repository?.let { repo ->
            persistenceLoader.execute {
                runCatching {
                    val loaded = repo.load()
                    loaded.forEach { record ->
                        incidents[record.incidentId] = record
                        fingerprintToIncident[record.fingerprint] = record.incidentId
                        sequence.updateAndGet { current -> maxOf(current, shortSequence(record.shortId)) }
                        adjustIncidentCounts(record.moduleId, record.service, null, record.status)
                    }
                    plugin.logger.info("[Diagnostics] Loaded ${loaded.size} persisted incidents.")
                }.onFailure { log("Could not load persisted incidents", it) }
            }
        }

        scheduler.scheduleAtFixedRate(
            { dispatchSummaries() },
            config.summaryIntervalSeconds,
            config.summaryIntervalSeconds,
            java.util.concurrent.TimeUnit.SECONDS
        )

        net.lazz.core.event.EventBus.failureSink = { failure, eventClass ->
            capture(
                severity = DiagnosticSeverity.ERROR,
                message = "Managed event listener failed: $eventClass",
                throwable = failure,
                category = "event",
                operation = eventClass
            )
        }
        net.lazz.core.services.smartiventory.SmartInventory.failureSink = { failure, operation, owner ->
            capture(
                severity = DiagnosticSeverity.ERROR,
                message = "SmartInventory $operation failed",
                throwable = failure,
                category = "smartinventory",
                operation = operation,
                moduleId = owner?.takeIf { it.isNotBlank() && it != "services" && it != "modules" && it != "diagnostics" }
            )
        }

        plugin.logger.info("[Diagnostics] Started. Discord=${config.discordEnabled}.")
    }

    @OnDisable
    fun onDisable() {
        if (!started.compareAndSet(true, false)) return
        runCatching {
            incidents.values.forEach { repository?.persist(it) }
            repository?.close()
        }.onFailure { log("Final diagnostics flush failed", it) }
        runCatching { dispatcher?.close() }
        runCatching { healthMonitor?.close() }
        runCatching { inGameNotifications?.close() }
        net.lazz.core.event.EventBus.failureSink = null
        net.lazz.core.services.smartiventory.SmartInventory.failureSink = null
        scheduler.shutdownNow()
        persistenceLoader.shutdown()
        subscribers.clear()
    }

    // ================= CAPTURE CONTEXT =================

    fun <T> withContext(incidentContext: IncidentContext, block: () -> T): T {
        val previous = context.get()
        context.set(incidentContext)
        return try {
            block()
        } finally {
            if (previous == null) context.remove() else context.set(previous)
        }
    }

    fun currentContext(): IncidentContext? = context.get()

    private fun captureEnabled(category: String?): Boolean {
        return when (category?.lowercase()) {
            null -> true
            "module-load", "module-enable", "module-disable", "module-unload",
            "module-reload" -> config.captureModuleLifecycle
            "service-load", "service-start", "service-disable", "service-reload" ->
                config.captureServiceLifecycle
            "task" -> config.captureManagedTasks
            "event" -> config.captureManagedEvents
            "command" -> config.captureManagedCommands
            "module-callback" -> config.captureManagedCallbacks
            "module-log", "service-log" -> config.captureLoggerErrors
            "external" -> config.captureExternalLogs
            "degraded", "health" -> config.healthEnabled
            "smartinventory", "provider" -> true
            else -> true
        }
    }

    fun capture(
        severity: DiagnosticSeverity,
        message: String,
        throwable: Throwable? = null,
        attributes: Map<String, Any?> = emptyMap(),
        category: String? = null,
        moduleId: String? = null,
        service: String? = null,
        operation: String? = null
    ): DiagnosticSnapshot? {
        if (!config.enabled) return null
        if (severity.ordinal < config.captureMinimumSeverity.ordinal) return null
        if (!captureEnabled(category)) return null

        val inherited = context.get()
        val resolved = IncidentContext(
            sourceType = when {
                moduleId != null || inherited?.moduleId != null -> DiagnosticSourceType.MODULE
                service != null || inherited?.service != null -> DiagnosticSourceType.SERVICE
                inherited != null -> inherited.sourceType
                else -> DiagnosticSourceType.UNKNOWN
            },
            moduleId = moduleId ?: inherited?.moduleId,
            moduleVersion = inherited?.moduleVersion,
            service = service ?: inherited?.service,
            operation = operation ?: inherited?.operation,
            category = category ?: inherited?.category,
            correlationId = inherited?.correlationId
        )
        return runCatching {
            reportInternal(resolved, severity, message, throwable, attributes)
        }.onFailure { log("Diagnostics capture failed; original execution continues", it) }.getOrNull()
    }

    fun onModuleLifecycle(moduleId: String, moduleVersion: String?, state: String, error: Throwable? = null) {
        val health = when (state.uppercase()) {
            "ENABLED", "LOADED", "RUNNING" -> HealthStatus.HEALTHY
            "ENABLING", "LOADING", "VALIDATING", "STARTING" -> HealthStatus.STARTING
            "DISABLING", "UNLOADING", "STOPPING" -> HealthStatus.STOPPING
            "DISABLED", "UNLOADED" -> HealthStatus.DISABLED
            "FAILED" -> HealthStatus.FAILED
            "DEGRADED" -> HealthStatus.DEGRADED
            else -> HealthStatus.UNKNOWN
        }
        healthMonitor?.report(moduleId, null, health, error?.message, emptyMap())
        notifyHealth(moduleId, null, health, error?.message)
        if (error != null) {
            capture(
                severity = IncidentClassifier.defaultSeverity("module-${state.lowercase()}"),
                message = "Module lifecycle '$state' failed",
                throwable = error,
                category = "module-${state.lowercase()}",
                moduleId = moduleId
            )
        }
    }

    fun onServiceLifecycle(service: String, state: String, error: Throwable? = null) {
        val health = when (state.uppercase()) {
            "ENABLED", "LOADED", "RUNNING", "HEALTHY" -> HealthStatus.HEALTHY
            "STARTING" -> HealthStatus.STARTING
            "STOPPING" -> HealthStatus.STOPPING
            "DISABLED" -> HealthStatus.DISABLED
            "FAILED" -> HealthStatus.FAILED
            "DEGRADED" -> HealthStatus.DEGRADED
            else -> HealthStatus.UNKNOWN
        }
        healthMonitor?.report(null, service, health, error?.message, emptyMap())
        notifyHealth(null, service, health, error?.message)
        if (error != null) {
            capture(
                severity = IncidentClassifier.defaultSeverity("service-${state.lowercase()}"),
                message = "Service lifecycle '$state' failed",
                throwable = error,
                category = "service-${state.lowercase()}",
                service = service
            )
        }
    }

    // ================= PUBLIC API =================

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
        val source = when {
            moduleId != null -> DiagnosticSourceType.MODULE
            service != null -> DiagnosticSourceType.SERVICE
            else -> DiagnosticSourceType.UNKNOWN
        }
        return reportInternal(
            IncidentContext(
                sourceType = source,
                moduleId = moduleId,
                moduleVersion = moduleVersion(moduleId),
                service = service,
                operation = operation,
                correlationId = correlationId
            ),
            severity,
            message,
            throwable,
            attributes
        )
    }

    override fun reportHealth(
        service: String,
        status: HealthStatus,
        message: String?,
        attributes: Map<String, String>,
        moduleId: String?
    ) {
        healthMonitor?.report(moduleId, service, status, message, attributes)
        notifyHealth(moduleId, service, status, message)
    }

    override fun registerHealthCheck(
        id: String,
        interval: Duration,
        timeout: Duration,
        moduleId: String?,
        check: HealthCheck
    ): AutoCloseable {
        val monitor = healthMonitor
            ?: return AutoCloseable { }
        val inherited = context.get()
        return monitor.register(
            id = id,
            interval = interval,
            timeout = timeout,
            moduleId = moduleId ?: inherited?.moduleId,
            service = inherited?.service,
            check = check
        )
    }

    override fun incidentsForModule(moduleId: String, limit: Int): List<DiagnosticSnapshot> =
        incidents.values
            .asSequence()
            .filter { it.moduleId.equals(moduleId, ignoreCase = true) }
            .sortedByDescending { it.lastSeenAt }
            .take(limit.coerceIn(1, 1_000))
            .map { it.toSnapshot() }
            .toList()

    override fun incidentsForService(service: String, limit: Int): List<DiagnosticSnapshot> =
        incidents.values
            .asSequence()
            .filter { it.service.equals(service, ignoreCase = true) }
            .sortedByDescending { it.lastSeenAt }
            .take(limit.coerceIn(1, 1_000))
            .map { it.toSnapshot() }
            .toList()

    override fun incident(incidentId: String): DiagnosticSnapshot? {
        val normalized = incidentId.trim()
        val direct = incidents[normalized] ?: incidents.values.firstOrNull {
            it.shortId.equals(normalized, ignoreCase = true)
        }
        return direct?.toSnapshot()
    }

    override fun acknowledge(incidentId: String, actor: String, note: String?): Boolean =
        changeStatus(incidentId, actor, note, DiagnosticStatus.ACKNOWLEDGED)

    override fun investigate(incidentId: String, actor: String, note: String?): Boolean =
        changeStatus(incidentId, actor, note, DiagnosticStatus.INVESTIGATING)

    override fun resolve(incidentId: String, actor: String, note: String?): Boolean =
        changeStatus(incidentId, actor, note, DiagnosticStatus.RESOLVED)

    override fun suppress(incidentId: String, actor: String, note: String?, duration: Duration?): Boolean {
        val record = findRecord(incidentId) ?: return false
        val until = duration?.let { System.currentTimeMillis() + it.toMillis() } ?: Long.MAX_VALUE
        suppressUntil[record.incidentId] = until
        return changeStatus(incidentId, actor, note, DiagnosticStatus.SUPPRESSED)
    }

    override fun reopen(incidentId: String, actor: String, note: String?): Boolean {
        val record = findRecord(incidentId) ?: return false
        suppressUntil.remove(record.incidentId)
        return changeStatus(incidentId, actor, note, DiagnosticStatus.OPEN)
    }

    override fun healthForModule(moduleId: String): HealthSnapshot? = healthMonitor?.healthForModule(moduleId)

    override fun healthForService(service: String): HealthSnapshot? = healthMonitor?.healthForService(service)

    override fun moduleHealth(): List<HealthSnapshot> = healthMonitor?.modules() ?: emptyList()

    override fun serviceHealth(): List<HealthSnapshot> = healthMonitor?.services() ?: emptyList()

    override fun statistics(): DiagnosticStatistics {
        val values = incidents.values
        val open = values.count { it.status !in setOf(DiagnosticStatus.RESOLVED, DiagnosticStatus.SUPPRESSED) }
        return DiagnosticStatistics(
            totalIncidents = values.size,
            openIncidents = open,
            criticalIncidents = values.count { it.severity == DiagnosticSeverity.CRITICAL && it.status != DiagnosticStatus.RESOLVED },
            errorIncidents = values.count { it.severity == DiagnosticSeverity.ERROR && it.status != DiagnosticStatus.RESOLVED },
            warningIncidents = values.count { it.severity == DiagnosticSeverity.WARNING && it.status != DiagnosticStatus.RESOLVED },
            resolvedIncidents = values.count { it.status == DiagnosticStatus.RESOLVED },
            suppressedIncidents = values.count { it.status == DiagnosticStatus.SUPPRESSED },
            degradedModules = healthMonitor?.modules()?.count { it.status in BAD_HEALTH }.orZero(),
            unavailableServices = healthMonitor?.services()?.count {
                it.status in setOf(HealthStatus.FAILED, HealthStatus.UNHEALTHY)
            }.orZero(),
            pendingNotifications = dispatcher?.pending() ?: 0,
            droppedNotifications = dispatcher?.droppedCount() ?: 0
        )
    }

    override fun serverInfo() = config.server

    override fun subscribe(listener: (DiagnosticEvent) -> Unit): AutoCloseable {
        subscribers += listener
        return AutoCloseable { subscribers -= listener }
    }

    // ================= QUERY / ADMIN =================

    fun query(
        status: DiagnosticStatus? = null,
        severity: DiagnosticSeverity? = null,
        moduleId: String? = null,
        service: String? = null,
        exceptionType: String? = null,
        from: Long? = null,
        to: Long? = null,
        minimumOccurrences: Long? = null,
        offset: Int = 0,
        limit: Int = 50,
        sort: Sort = Sort.RECENT
    ): List<DiagnosticSnapshot> {
        val comparator = when (sort) {
            Sort.RECENT -> compareByDescending<IncidentRecord> { it.lastSeenAt }
            Sort.OLDEST -> compareBy<IncidentRecord> { it.firstSeenAt }
            Sort.SEVERITY -> compareByDescending<IncidentRecord> { it.severity.ordinal }
                .thenByDescending { it.lastSeenAt }
            Sort.OCCURRENCES -> compareByDescending<IncidentRecord> { it.occurrences }
        }
        return incidents.values
            .asSequence()
            .filter { status == null || it.status == status }
            .filter { severity == null || it.severity == severity }
            .filter { moduleId == null || it.moduleId.equals(moduleId, true) }
            .filter { service == null || it.service.equals(service, true) }
            .filter { exceptionType == null || it.exceptionType.equals(exceptionType, true) }
            .filter { from == null || it.firstSeenAt >= from }
            .filter { to == null || it.lastSeenAt <= to }
            .filter { minimumOccurrences == null || it.occurrences >= minimumOccurrences }
            .sortedWith(comparator)
            .drop(offset.coerceAtLeast(0))
            .take(limit.coerceIn(1, 500))
            .map { it.toSnapshot() }
            .toList()
    }

    fun exportReport(incidentId: String): String? {
        val record = findRecord(incidentId) ?: return null
        return buildString {
            appendLine("LazzEngine incident report")
            appendLine("Incident: ${record.shortId} (${record.incidentId})")
            appendLine("Severity: ${record.severity}")
            appendLine("Status: ${record.status}")
            appendLine("Server: ${record.server.name} [${record.server.id}] ${record.server.environment}")
            appendLine("Network: ${record.server.network ?: "n/a"} | Region: ${record.server.region ?: "n/a"} | Instance: ${record.server.instanceId ?: "n/a"}")
            appendLine("Module: ${record.moduleId ?: "n/a"} ${record.moduleVersion ?: ""}")
            appendLine("Service: ${record.service ?: "n/a"}")
            appendLine("Operation: ${record.operation ?: "n/a"}")
            appendLine("Exception: ${record.exceptionType ?: "n/a"}")
            appendLine("Message: ${record.message}")
            appendLine("Source: ${record.className ?: "n/a"}.${record.methodName ?: "n/a"} " +
                "${record.fileName ?: "n/a"}:${record.lineNumber ?: "n/a"}")
            appendLine("Thread: ${record.thread ?: "n/a"}")
            appendLine("First seen: ${java.time.Instant.ofEpochMilli(record.firstSeenAt)}")
            appendLine("Last seen: ${java.time.Instant.ofEpochMilli(record.lastSeenAt)}")
            appendLine("Occurrences: ${record.occurrences}")
            appendLine("Notification: ${record.notificationState}")
            if (record.attributes.isNotEmpty()) {
                appendLine("Attributes:")
                record.attributes.forEach { (key, value) -> appendLine("  $key=$value") }
            }
            if (record.notes != null) appendLine("Notes: ${record.notes}")
            appendLine("Stack trace:")
            appendLine(record.stackTrace ?: "n/a")
        }
    }

    fun reloadConfig(): DiagnosticsConfig {
        config = DiagnosticsConfig.load(plugin)
        if (config.storageEnabled && repository == null) {
            repository = IncidentRepository(
                directory = File(plugin.dataFolder, "diagnostics/incidents"),
                retentionDays = config.retentionDays,
                maximumIncidents = config.maximumIncidents,
                log = ::log
            )
        }
        return config
    }

    fun discordStatus(): Map<String, String> = dispatcher?.destinationStatus() ?: emptyMap()
    fun lastDiscordError(): String? = dispatcher?.lastError()
    fun lastNotificationAt(): Long = dispatcher?.lastSentAt() ?: 0
    fun notificationsSent(): Long = dispatcher?.sentCount() ?: 0
    fun notificationsFailed(): Long = dispatcher?.failedCount() ?: 0
    fun notificationsPending(): Int = dispatcher?.pending() ?: 0
    fun notificationsDropped(): Long = dispatcher?.droppedCount() ?: 0
    fun isDiscordEnabled(): Boolean = config.discordEnabled && config.destinations.any { it.enabled }

    fun sendDiscordTest(destinationId: String? = null): Boolean {
        val dispatcher = dispatcher ?: return false
        val destination = config.destinations.firstOrNull {
            it.enabled && (destinationId == null || it.id.equals(destinationId, true))
        } ?: return false
        return dispatcher.enqueueTest(destination)
    }

    fun resendNotification(incidentId: String): Boolean {
        val record = findRecord(incidentId) ?: return false
        val count = dispatcher?.enqueue(record.toSnapshot(), NotificationKind.NEW) ?: 0
        return count > 0
    }

    // ================= INTERNAL =================

    private fun reportInternal(
        incidentContext: IncidentContext,
        severity: DiagnosticSeverity,
        rawMessage: String,
        throwable: Throwable?,
        attributes: Map<String, Any?>
    ): DiagnosticSnapshot {
        val now = System.currentTimeMillis()
        val message = IncidentSanitizer.sanitizeMessage(rawMessage).ifBlank { "Unspecified diagnostic" }
        val firstFrame = throwable?.stackTrace?.firstOrNull {
            !it.className.startsWith("net.lazz.core.services.diagnostics")
        }
        val moduleId = IncidentSanitizer.sanitizeIdentifier(incidentContext.moduleId)
        val service = IncidentSanitizer.sanitizeIdentifier(incidentContext.service)
        val operation = IncidentSanitizer.sanitizeIdentifier(incidentContext.operation)
        val moduleVersion = incidentContext.moduleVersion ?: moduleVersion(moduleId)
        val exceptionType = throwable?.javaClass?.name
        val fingerprint = if (config.groupingEnabled) {
            IncidentFingerprint.create(
                moduleId = moduleId,
                service = service,
                operation = operation,
                exceptionType = exceptionType,
                className = firstFrame?.className,
                methodName = firstFrame?.methodName,
                message = message,
                stackTrace = throwable?.stackTrace
                    ?.take(6)
                    ?.map { "${it.className}.${it.methodName}(${it.fileName ?: "Unknown"})" }
                    ?: emptyList()
            )
        } else {
            UUID.randomUUID().toString()
        }

        val existingId = fingerprintToIncident[fingerprint]
        val existing = existingId?.let { incidents[it] }

        if (existing != null) {
            val reopened = existing.status == DiagnosticStatus.RESOLVED && config.reopenResolved
            val suppressed = existing.status == DiagnosticStatus.SUPPRESSED &&
                (suppressUntil[existing.incidentId] ?: 0) > now
            val suppressionExpired = existing.status == DiagnosticStatus.SUPPRESSED && !suppressed
            val newStatus = when {
                suppressed -> DiagnosticStatus.SUPPRESSED
                suppressionExpired -> DiagnosticStatus.OPEN
                reopened -> DiagnosticStatus.OPEN
                else -> existing.status
            }
            val escalated = severity.ordinal > existing.severity.ordinal
            val sanitizedAttributes = if (attributes.isEmpty()) emptyMap()
                else IncidentSanitizer.sanitizeAttributes(attributes)
            val updated = existing.copy(
                severity = if (escalated) severity else existing.severity,
                status = newStatus,
                moduleVersion = moduleVersion ?: existing.moduleVersion,
                service = service ?: existing.service,
                operation = operation ?: existing.operation,
                exceptionType = exceptionType ?: existing.exceptionType,
                message = message,
                className = firstFrame?.className ?: existing.className,
                methodName = firstFrame?.methodName ?: existing.methodName,
                fileName = firstFrame?.fileName ?: existing.fileName,
                lineNumber = firstFrame?.lineNumber ?: existing.lineNumber,
                stackTrace = if (escalated) {
                    IncidentSanitizer.sanitizeStack(throwable?.stackTraceToString()) ?: existing.stackTrace
                } else existing.stackTrace,
                causeChain = if (escalated) causeChain(throwable).ifEmpty { existing.causeChain } else existing.causeChain,
                suppressed = if (escalated) suppressedList(throwable).ifEmpty { existing.suppressed } else existing.suppressed,
                thread = Thread.currentThread().name,
                lastSeenAt = now,
                occurrences = existing.occurrences + 1,
                attributes = existing.attributes + sanitizedAttributes,
                correlationId = incidentContext.correlationId ?: existing.correlationId,
                now = now,
                statusHistory = if (reopened) {
                    existing.statusHistory + StatusChange(
                        actor = "engine",
                        at = now,
                        reason = "reopened by recurrence",
                        from = DiagnosticStatus.RESOLVED,
                        to = DiagnosticStatus.OPEN
                    )
                } else existing.statusHistory
            )
            incidents[updated.incidentId] = updated
            persistIfDue(updated, force = escalated || reopened)
            val eventType = when {
                escalated -> DiagnosticEvent.Type.SEVERITY_CHANGED
                reopened -> DiagnosticEvent.Type.CREATED
                else -> DiagnosticEvent.Type.UPDATED
            }
            if (escalated || reopened) {
                notifyEvent(
                    DiagnosticEvent(
                        type = eventType,
                        incident = updated.toSnapshot(),
                        previousStatus = existing.status,
                        previousSeverity = existing.severity
                    )
                )
            }
            if (escalated) dispatch(updated, NotificationKind.ESCALATION)
            dispatchUpdates(updated)
            return updated.toSnapshot()
        }

        val incidentId = "LZ-${config.server.id}-${UUID.randomUUID().toString().take(8)}"
        val shortId = "LZ-%06d".format(sequence.incrementAndGet())
        val sanitizedStack = IncidentSanitizer.sanitizeStack(throwable?.stackTraceToString())
        val causes = causeChain(throwable)
        val sanitizedAttributes = IncidentSanitizer.sanitizeAttributes(attributes)
        val record = IncidentRecord(
            incidentId = incidentId,
            shortId = shortId,
            fingerprint = fingerprint,
            severity = severity,
            status = DiagnosticStatus.OPEN,
            server = config.server,
            sourceType = incidentContext.sourceType,
            moduleId = moduleId,
            moduleVersion = moduleVersion,
            service = service,
            operation = operation,
            category = incidentContext.category,
            exceptionType = exceptionType,
            message = message,
            className = firstFrame?.className,
            methodName = firstFrame?.methodName,
            fileName = firstFrame?.fileName,
            lineNumber = firstFrame?.lineNumber,
            stackTrace = sanitizedStack,
            causeChain = causes,
            suppressed = suppressedList(throwable),
            thread = Thread.currentThread().name,
            firstSeenAt = now,
            lastSeenAt = now,
            occurrences = 1,
            attributes = sanitizedAttributes,
            correlationId = incidentContext.correlationId,
            notificationState = "PENDING",
            now = now
        )
        incidents[incidentId] = record
        fingerprintToIncident[fingerprint] = incidentId
        pruneMaximum()
        persistIfDue(record, force = true)
        notifyEvent(DiagnosticEvent(DiagnosticEvent.Type.CREATED, record.toSnapshot()))
        dispatch(record, NotificationKind.NEW)
        adjustIncidentCounts(moduleId, service, null, record.status)
        return record.toSnapshot()
    }

    private fun changeStatus(
        incidentId: String,
        actor: String,
        note: String?,
        target: DiagnosticStatus
    ): Boolean {
        val record = findRecord(incidentId) ?: return false
        if (record.status == target) return true
        val safeActor = IncidentSanitizer.sanitizeIdentifier(actor) ?: "unknown"
        val safeNote = note?.let(IncidentSanitizer::sanitizeMessage)
        val updated = record.copy(
            status = target,
            resolvedBy = if (target == DiagnosticStatus.RESOLVED) safeActor else record.resolvedBy,
            acknowledgedBy = if (target == DiagnosticStatus.ACKNOWLEDGED) safeActor else record.acknowledgedBy,
            notes = listOfNotNull(record.notes, safeNote).joinToString(" | ").ifBlank { null },
            now = System.currentTimeMillis(),
            statusHistory = record.statusHistory + StatusChange(
                actor = safeActor,
                at = System.currentTimeMillis(),
                reason = safeNote,
                from = record.status,
                to = target
            )
        )
        incidents[updated.incidentId] = updated
        persistIfDue(updated, force = true)
        notifyEvent(
            DiagnosticEvent(
                type = if (target == DiagnosticStatus.RESOLVED) {
                    DiagnosticEvent.Type.RESOLVED
                } else DiagnosticEvent.Type.STATUS_CHANGED,
                incident = updated.toSnapshot(),
                previousStatus = record.status
            )
        )
        if (target == DiagnosticStatus.RESOLVED) dispatch(updated, NotificationKind.RESOLVED)
        if (target == DiagnosticStatus.OPEN) suppressUntil.remove(record.incidentId)
        dispatchUpdates(updated)
        adjustIncidentCounts(record.moduleId, record.service, record.status, updated.status)
        return true
    }

    private fun handleHealthCheck(
        registration: HealthMonitor.HealthCheckRegistration,
        result: HealthCheckResult,
        previous: HealthStatus?,
        failure: Throwable?
    ) {
        val serviceName = registration.service ?: "health:${registration.id}"
        healthMonitor?.report(
            moduleId = registration.moduleId,
            service = serviceName,
            status = result.status,
            message = result.message,
            attributes = result.attributes
        )
        notifyHealth(registration.moduleId, serviceName, result.status, result.message)

        val bad = result.status in setOf(HealthStatus.DEGRADED, HealthStatus.UNHEALTHY, HealthStatus.FAILED)
        val wasBad = previous != null && previous in setOf(HealthStatus.DEGRADED, HealthStatus.UNHEALTHY, HealthStatus.FAILED)
        if (bad && !wasBad) {
            val severity = when (result.status) {
                HealthStatus.DEGRADED -> DiagnosticSeverity.WARNING
                HealthStatus.UNHEALTHY -> DiagnosticSeverity.ERROR
                else -> DiagnosticSeverity.CRITICAL
            }
            capture(
                severity = severity,
                message = "Health check '${registration.id}' reported ${result.status}" +
                    (result.message?.let { ": $it" } ?: ""),
                throwable = failure,
                attributes = result.attributes,
                category = "degraded",
                moduleId = registration.moduleId,
                service = serviceName,
                operation = "health-check"
            )
        } else if (!bad && wasBad) {
            val latest = incidents.values
                .filter {
                    it.service.equals(serviceName, true) ||
                        (registration.moduleId != null && it.moduleId.equals(registration.moduleId, true))
                }
                .filter { it.status != DiagnosticStatus.RESOLVED }
                .maxByOrNull { it.lastSeenAt }
            latest?.let { dispatch(it, NotificationKind.RECOVERY) }
        }
    }

    private fun dispatch(record: IncidentRecord, kind: NotificationKind) {
        if (record.status == DiagnosticStatus.SUPPRESSED &&
            (suppressUntil[record.incidentId] ?: 0) > System.currentTimeMillis()
        ) {
            markNotification(record.incidentId, "SUPPRESSED")
            return
        }
        val count = dispatcher?.enqueue(record.toSnapshot(), kind) ?: 0
        if (count == 0) {
            markNotification(record.incidentId, "LOCAL_ONLY")
        }
    }

    private fun dispatchUpdates(record: IncidentRecord) {
        if (!config.discordMessageUpdates || record.notificationRefs.isEmpty()) return
        val dispatcher = dispatcher ?: return
        val now = System.currentTimeMillis()
        val last = lastDiscordUpdateAt[record.incidentId] ?: 0
        if (now - last < config.discordUpdateIntervalSeconds * 1_000) return
        var queued = false
        record.notificationRefs.forEach { (destination, messageId) ->
            if (dispatcher.enqueueUpdate(record.toSnapshot(), destination, messageId)) {
                queued = true
            }
        }
        if (queued) lastDiscordUpdateAt[record.incidentId] = now
    }

    private fun onNotificationState(incidentId: String, state: String) {
        markNotification(incidentId, state)
    }

    private fun onDiscordSent(incidentId: String, destinationId: String, messageId: String?) {
        if (messageId.isNullOrBlank()) return
        val record = incidents[incidentId] ?: return
        incidents[incidentId] = record.copy(
            notificationRefs = record.notificationRefs + (destinationId to messageId)
        ).also { persistIfDue(it, force = true) }
    }

    private fun onDiscordUpdateFailed(incidentId: String, destinationId: String) {
        val record = incidents[incidentId] ?: return
        incidents[incidentId] = record.copy(
            notificationRefs = record.notificationRefs - destinationId
        ).also { persistIfDue(it, force = true) }
    }

    private fun markNotification(incidentId: String, state: String) {
        val record = incidents[incidentId] ?: return
        incidents[incidentId] = record.withNotificationState(state)
    }

    private fun dispatchSummaries() {
        val dispatcher = dispatcher ?: return
        val now = System.currentTimeMillis()
        incidents.values
            .asSequence()
            .filter { it.status !in setOf(DiagnosticStatus.RESOLVED, DiagnosticStatus.SUPPRESSED) }
            .filter { it.severity.ordinal >= config.captureMinimumSeverity.ordinal }
            .filter { (lastSummaryAt[it.incidentId] ?: 0) < it.lastSeenAt }
            .sortedByDescending { it.lastSeenAt }
            .take(10)
            .forEach { record ->
                if (dispatcher.enqueue(record.toSnapshot(), NotificationKind.SUMMARY) > 0) {
                    lastSummaryAt[record.incidentId] = now
                }
            }
    }

    private fun notifyHealth(
        moduleId: String?,
        service: String?,
        status: HealthStatus,
        message: String?
    ) {
        val snapshot = healthMonitor?.let {
            moduleId?.let { id -> it.healthForModule(id) } ?: service?.let { s -> it.healthForService(s) }
        } ?: HealthSnapshot(moduleId = moduleId, service = service, status = status, message = message)
        notifyEvent(DiagnosticEvent(DiagnosticEvent.Type.HEALTH_CHANGED, health = snapshot))
    }

    private fun notifyEvent(event: DiagnosticEvent) {
        subscribers.forEach { listener ->
            runCatching { listener(event) }
                .onFailure { log("Diagnostics subscriber failed; isolated", it) }
        }
        runCatching { scheduleMenuRefresh() }
            .onFailure { log("Could not refresh diagnostics indicators", it) }
    }

    private fun scheduleMenuRefresh() {
        if (!menuRefreshScheduled.compareAndSet(false, true)) return
        scheduler.schedule({
            try {
                net.lazz.core.services.smartiventory.SmartInventorySyncRegistry.refresh(plugin, "diagnostics")
            } catch (failure: Throwable) {
                log("Could not refresh diagnostics indicators", failure)
            } finally {
                menuRefreshScheduled.set(false)
            }
        }, 500, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    private fun persistIfDue(record: IncidentRecord, force: Boolean) {
        val now = System.currentTimeMillis()
        val last = lastPersistAt[record.incidentId] ?: 0
        if (!force && now - last < 2_000 && record.occurrences % 25L != 0L) return
        lastPersistAt[record.incidentId] = now
        repository?.persist(record)
    }

    private fun pruneMaximum() {
        val maximum = config.maximumIncidents
        if (incidents.size <= maximum) return
        val overflow = incidents.size - maximum
        incidents.values
            .sortedWith(compareBy<IncidentRecord> { it.status == DiagnosticStatus.RESOLVED }
                .thenBy { it.lastSeenAt })
            .take(overflow)
            .forEach { record ->
                adjustIncidentCounts(record.moduleId, record.service, record.status, null)
                incidents.remove(record.incidentId)
                fingerprintToIncident.remove(record.fingerprint, record.incidentId)
                lastPersistAt.remove(record.incidentId)
                lastSummaryAt.remove(record.incidentId)
                lastDiscordUpdateAt.remove(record.incidentId)
            }
    }

    private fun adjustIncidentCounts(
        moduleId: String?,
        service: String?,
        previous: DiagnosticStatus?,
        next: DiagnosticStatus?
    ) {
        val delta = (if (next != null && isActive(next)) 1 else 0) -
            (if (previous != null && isActive(previous)) 1 else 0)
        if (delta == 0) return
        if (!moduleId.isNullOrBlank()) {
            adjustCount(moduleActiveCounts, moduleId.lowercase(), delta)
            healthMonitor?.updateModuleIncidentCount(moduleId, moduleActiveCounts[moduleId.lowercase()]?.get() ?: 0)
        }
        if (!service.isNullOrBlank()) {
            adjustCount(serviceActiveCounts, service.lowercase(), delta)
            healthMonitor?.updateServiceIncidentCount(service, serviceActiveCounts[service.lowercase()]?.get() ?: 0)
        }
    }

    private fun adjustCount(map: ConcurrentHashMap<String, AtomicInteger>, key: String, delta: Int) {
        map.compute(key) { _, current ->
            val value = (current?.get() ?: 0) + delta
            if (value <= 0) null else AtomicInteger(value)
        }
    }

    private fun isActive(status: DiagnosticStatus): Boolean = status != DiagnosticStatus.RESOLVED

    private fun findRecord(incidentId: String): IncidentRecord? =
        incidents[incidentId]
            ?: incidents.values.firstOrNull { it.shortId.equals(incidentId, true) }

    private fun moduleVersion(moduleId: String?): String? {
        if (moduleId.isNullOrBlank()) return null
        return runCatching {
            plugin.services.getOrNull<ModuleService>()?.getDescription(moduleId)?.version
        }.getOrNull()
    }

    private fun causeChain(throwable: Throwable?): List<String> {
        val result = mutableListOf<String>()
        var current = throwable?.cause
        var depth = 0
        while (current != null && depth < 8) {
            result += IncidentSanitizer.sanitizeMessage(
                "${current.javaClass.name}: ${current.message ?: "no message"}"
            )
            current = current.cause
            depth++
        }
        return result
    }

    private fun suppressedList(throwable: Throwable?): List<String> =
        throwable?.suppressed
            ?.take(8)
            ?.map {
                IncidentSanitizer.sanitizeMessage("${it.javaClass.name}: ${it.message ?: "no message"}")
            }
            .orEmpty()

    private fun shortSequence(shortId: String): Long =
        shortId.removePrefix("LZ-").toLongOrNull() ?: 0

    private fun log(message: String, failure: Throwable?) {
        runCatching {
            if (failure == null) {
                plugin.logger.warning("[Diagnostics] $message")
            } else {
                plugin.logger.warning("[Diagnostics] $message: ${failure.message}")
            }
        }
    }

    private fun Int?.orZero(): Int = this ?: 0

    private companion object {
        val BAD_HEALTH = setOf(HealthStatus.DEGRADED, HealthStatus.UNHEALTHY, HealthStatus.FAILED)
    }
}
