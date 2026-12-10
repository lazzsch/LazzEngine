package net.lazz.core.services.diagnostics

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.api.diagnostics.DiagnosticSnapshot
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

enum class NotificationKind {
    NEW,
    ESCALATION,
    RESOLVED,
    RECOVERY,
    SUMMARY,
    UPDATE,
    TEST,
    STARTUP,
    SHUTDOWN
}

data class NotificationMessage(
    val kind: NotificationKind,
    val incident: DiagnosticSnapshot?,
    val title: String,
    val body: String? = null
)

data class NotificationResult(
    val success: Boolean,
    val httpStatus: Int? = null,
    val retryAfterMillis: Long? = null,
    val permanent: Boolean = false,
    val error: String? = null,
    val messageId: String? = null
)

fun interface NotificationProvider {
    fun send(destination: DiscordDestination, message: NotificationMessage): NotificationResult
}

fun interface MessageUpdateProvider {
    fun update(
        destination: DiscordDestination,
        messageId: String,
        message: NotificationMessage
    ): NotificationResult
}

/**
 * Discord webhook transport. The webhook is treated as a secret and never included in
 * return values, logs or exception messages.
 */
class DiscordWebhookProvider(
    private val username: String,
    private val avatarUrl: String,
    private val log: (String) -> Unit
) : NotificationProvider, MessageUpdateProvider {

    private val client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build()
    private val gson = com.google.gson.Gson()

    override fun send(destination: DiscordDestination, message: NotificationMessage): NotificationResult {
        val webhook = destination.resolveWebhook()
        if (webhook.isNullOrBlank()) {
            return NotificationResult(
                success = false,
                permanent = true,
                error = "webhook is not configured for destination '${destination.id}'"
            )
        }
        val endpoint = if ("?" in webhook) "$webhook&wait=true" else "$webhook?wait=true"
        return request(destination, endpoint, "POST", buildPayload(destination, message))
    }

    override fun update(
        destination: DiscordDestination,
        messageId: String,
        message: NotificationMessage
    ): NotificationResult {
        val webhook = destination.resolveWebhook()
        if (webhook.isNullOrBlank() || messageId.isBlank()) {
            return NotificationResult(success = false, permanent = true, error = "message update unavailable")
        }
        val base = webhook.substringBefore("?").trimEnd('/')
        val endpoint = "$base/messages/$messageId"
        return request(destination, endpoint, "PATCH", buildPayload(destination, message))
    }

    private fun request(
        destination: DiscordDestination,
        endpoint: String,
        method: String,
        payload: JsonObject
    ): NotificationResult {
        val request = try {
            HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(gson.toJson(payload)))
                .build()
        } catch (failure: Exception) {
            log("Invalid Discord webhook configuration for '${destination.id}': ${failure.javaClass.simpleName}")
            return NotificationResult(false, permanent = true, error = "invalid webhook URL")
        }

        return try {
            val response = client.send(request, HttpResponse.BodyHandlers.ofString())
            when {
                response.statusCode() in 200..299 -> NotificationResult(
                    success = true,
                    httpStatus = response.statusCode(),
                    messageId = parseMessageId(response.body())
                )

                response.statusCode() == 429 -> NotificationResult(
                    success = false,
                    httpStatus = 429,
                    retryAfterMillis = parseRetryAfter(response.body()),
                    error = "rate limited by Discord"
                )

                response.statusCode() in 500..599 -> NotificationResult(
                    success = false,
                    httpStatus = response.statusCode(),
                    error = "Discord server error ${response.statusCode()}"
                )

                else -> NotificationResult(
                    success = false,
                    httpStatus = response.statusCode(),
                    permanent = response.statusCode() in setOf(400, 401, 403, 404),
                    error = "Discord returned ${response.statusCode()}"
                )
            }
        } catch (failure: Exception) {
            NotificationResult(
                success = false,
                error = "Discord request failed: ${failure.javaClass.simpleName}"
            )
        }
    }

    private fun buildPayload(destination: DiscordDestination, message: NotificationMessage): JsonObject {
        val incident = message.incident
        val color = when (message.kind) {
            NotificationKind.RECOVERY, NotificationKind.RESOLVED -> 0x2ECC71
            NotificationKind.TEST -> 0x3498DB
            else -> when (incident?.severity) {
                DiagnosticSeverity.INFO -> 0x3498DB
                DiagnosticSeverity.WARNING -> 0xF1C40F
                DiagnosticSeverity.ERROR -> 0xE67E22
                DiagnosticSeverity.CRITICAL -> 0xE74C3C
                else -> 0x95A5A6
            }
        }

        val embed = JsonObject().apply {
            addProperty("title", IncidentSanitizer.sanitizeMessage(message.title).take(240))
            message.body?.takeIf { it.isNotBlank() }?.let {
                addProperty("description", IncidentSanitizer.sanitizeMessage(it).take(3_800))
            }
            addProperty("color", color)
            addProperty("timestamp", Instant.now().toString())
            if (incident != null) {
                val fields = JsonArray()
                fun field(name: String, value: String?, inline: Boolean = true) {
                    if (value.isNullOrBlank()) return
                    fields.add(JsonObject().apply {
                        addProperty("name", name.take(200))
                        addProperty("value", IncidentSanitizer.sanitizeMessage(value).take(1_000))
                        addProperty("inline", inline)
                    })
                }
                field("Incident", incident.shortId)
                field("Server", incident.server.name)
                field("Environment", incident.server.environment.name)
                field("Network", incident.server.network)
                field("Region", incident.server.region)
                field("Instance", incident.server.instanceId)
                field("Module", incident.moduleId?.let { id -> listOfNotNull(id, incident.moduleVersion).joinToString(" ") })
                field("Service", incident.service)
                field("Operation", incident.operation)
                field("Exception", incident.exceptionType)
                field("Source", listOfNotNull(incident.className, incident.fileName?.let { file ->
                    incident.lineNumber?.let { "$file:$it" } ?: file
                }).joinToString(" ").ifBlank { null })
                field("Status", incident.status.name)
                field("Occurrences", incident.occurrences.toString())
                field("First seen", format(incident.firstSeenAt))
                field("Last seen", format(incident.lastSeenAt))
                if (fields.size() < 24) {
                    field("Message", incident.message.take(900), false)
                }
                add("fields", fields.take(25).let { list ->
                    JsonArray().apply { list.forEach(::add) }
                })
            }
        }

        return JsonObject().apply {
            username.takeIf { it.isNotBlank() }?.let { addProperty("username", it.take(80)) }
            avatarUrl.takeIf { it.isNotBlank() }?.let { addProperty("avatar_url", it) }
            add("embeds", JsonArray().apply { add(embed) })
            // Mentions are opt-in only. The engine never enables @everyone/@here by default.
            add("allowed_mentions", JsonObject().apply {
                add("parse", JsonArray())
                add("users", JsonArray())
                add("roles", JsonArray())
            })
        }
    }

    private fun parseRetryAfter(body: String): Long? {
        return runCatching {
            gson.fromJson(body, JsonObject::class.java)
                ?.get("retry_after")?.asDouble?.times(1_000)?.toLong()
        }.getOrNull()
    }

    private fun parseMessageId(body: String): String? {
        return runCatching {
            gson.fromJson(body, JsonObject::class.java)?.get("id")?.asString
        }.getOrNull()
    }

    private fun format(epochMillis: Long): String =
        DateTimeFormatter.ISO_OFFSET_DATE_TIME
            .withZone(ZoneOffset.UTC)
            .format(Instant.ofEpochMilli(epochMillis))
}

/**
 * Bounded, prioritized, asynchronous notification dispatcher. A diagnostics storm can
 * never grow memory without limit and Discord failures never block or crash the server.
 */
class NotificationDispatcher(
    private val config: () -> DiagnosticsConfig,
    private val provider: NotificationProvider,
    private val onState: (incidentId: String, state: String) -> Unit,
    private val log: (String, Throwable?) -> Unit,
    private val onSent: (incidentId: String, destinationId: String, messageId: String?) -> Unit =
        { _, _, _ -> },
    private val onUpdateFailed: (incidentId: String, destinationId: String) -> Unit =
        { _, _ -> }
) : AutoCloseable {

    companion object {
        private const val CAPACITY = 256
        private const val MAX_ATTEMPTS = 3
        private const val CIRCUIT_THRESHOLD = 5
        private const val CIRCUIT_RESET_MS = 60_000L
    }

    private data class Queued(
        val destination: DiscordDestination,
        val message: NotificationMessage,
        val attempts: Int = 0,
        val messageId: String? = null
    )

    private val queue = ArrayBlockingQueue<Queued>(CAPACITY)
    private val enqueueLock = Any()
    private val running = AtomicBoolean(true)
    private val dropped = AtomicLong()
    private val sent = AtomicLong()
    private val failed = AtomicLong()
    private val perDestination = ConcurrentHashMap<String, DestinationState>()
    @Volatile private var lastError: String? = null
    @Volatile private var lastSentAt: Long = 0
    private val thread = Thread(::loop, "lazz-diagnostics-discord").apply {
        isDaemon = true
        start()
    }

    private data class DestinationState(
        val lastSentAt: Long = 0,
        val windowStart: Long = 0,
        val windowCount: Int = 0,
        val consecutiveFailures: Int = 0,
        val openUntil: Long = 0
    )

    fun enqueue(incident: DiagnosticSnapshot, kind: NotificationKind): Int {
        val settings = config()
        if (!settings.discordEnabled) return 0
        val destinations = eligibleDestinations(settings, incident, kind)
        if (destinations.isEmpty()) return 0

        var queued = 0
        val message = NotificationMessage(
            kind = kind,
            incident = incident,
            title = titleFor(kind, incident),
            body = bodyFor(kind, incident)
        )
        destinations.forEach { destination ->
            if (enqueue(Queued(destination, message), incident.severity == DiagnosticSeverity.CRITICAL)) {
                queued++
            }
        }
        return queued
    }

    fun enqueueTest(destination: DiscordDestination): Boolean {
        val message = NotificationMessage(
            kind = NotificationKind.TEST,
            incident = null,
            title = "LazzEngine diagnostics test",
            body = "This is a manual test notification. No incident data is attached."
        )
        return enqueue(Queued(destination, message), true)
    }

    fun enqueueUpdate(
        incident: DiagnosticSnapshot,
        destinationId: String,
        messageId: String
    ): Boolean {
        val settings = config()
        if (!settings.discordEnabled || !settings.discordMessageUpdates) return false
        val destination = settings.destinations.firstOrNull {
            it.id.equals(destinationId, true) && it.enabled && it.configured
        } ?: return false
        val message = NotificationMessage(
            kind = NotificationKind.UPDATE,
            incident = incident,
            title = titleFor(NotificationKind.UPDATE, incident),
            body = bodyFor(NotificationKind.UPDATE, incident)
        )
        return enqueue(
            Queued(destination, message, messageId = messageId),
            incident.severity == DiagnosticSeverity.CRITICAL
        )
    }

    fun pending(): Int = queue.size
    fun droppedCount(): Long = dropped.get()
    fun sentCount(): Long = sent.get()
    fun failedCount(): Long = failed.get()
    fun lastError(): String? = lastError
    fun lastSentAt(): Long = lastSentAt

    fun destinationStatus(): Map<String, String> {
        val now = System.currentTimeMillis()
        return config().destinations.associate { destination ->
            val state = perDestination[destination.id]
            destination.id to when {
                !destination.enabled -> "DISABLED"
                !destination.configured -> "UNCONFIGURED"
                state != null && state.openUntil > now -> "CIRCUIT_OPEN"
                state != null && state.consecutiveFailures > 0 -> "DEGRADED"
                else -> "READY"
            }
        }
    }

    private fun enqueue(item: Queued, critical: Boolean): Boolean {
        synchronized(enqueueLock) {
            if (queue.offer(item)) return true
            if (!critical) {
                dropped.incrementAndGet()
                return false
            }
            // Critical messages may evict the oldest non-critical entry.
            val victim = queue.firstOrNull {
                it.message.incident?.severity != DiagnosticSeverity.CRITICAL
            }
            if (victim != null && queue.remove(victim)) {
                dropped.incrementAndGet()
                return queue.offer(item)
            }
            dropped.incrementAndGet()
            return false
        }
    }

    private fun loop() {
        while (running.get() || queue.isNotEmpty()) {
            val item = try {
                queue.poll(500, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                null
            } ?: continue

            val destination = item.destination
            val state = perDestination.getOrPut(destination.id) { DestinationState() }
            val now = System.currentTimeMillis()

            if (state.openUntil > now) {
                dropped.incrementAndGet()
                markState(item, "CIRCUIT_OPEN")
                continue
            }

            if (!withinRateLimit(destination, state, now)) {
                dropped.incrementAndGet()
                markState(item, "RATE_LIMITED")
                continue
            }

            val result = runCatching {
                if (item.messageId != null) {
                    val updater = provider as? MessageUpdateProvider
                        ?: return@runCatching NotificationResult(
                            success = false,
                            permanent = true,
                            error = "provider does not support message updates"
                        )
                    updater.update(destination, item.messageId, item.message)
                } else {
                    provider.send(destination, item.message)
                }
            }.getOrElse { failure ->
                NotificationResult(
                    success = false,
                    error = "provider failure: ${failure.javaClass.simpleName}"
                )
            }

            if (result.success) {
                sent.incrementAndGet()
                lastSentAt = System.currentTimeMillis()
                val latest = perDestination[destination.id] ?: state
                perDestination[destination.id] = latest.copy(
                    lastSentAt = now,
                    consecutiveFailures = 0,
                    openUntil = 0
                )
                markState(item, "SENT")
                item.message.incident?.let {
                    onSent(it.incidentId, destination.id, result.messageId ?: item.messageId)
                }
            } else {
                failed.incrementAndGet()
                lastError = result.error ?: "notification failed"
                val latest = perDestination[destination.id] ?: state
                val failures = latest.consecutiveFailures + 1
                perDestination[destination.id] = latest.copy(
                    consecutiveFailures = failures,
                    openUntil = if (failures >= CIRCUIT_THRESHOLD) now + CIRCUIT_RESET_MS else latest.openUntil
                )

                if (!result.permanent && item.attempts + 1 < MAX_ATTEMPTS) {
                    val delay = result.retryAfterMillis
                        ?: min(30_000L, 1_000L shl item.attempts)
                    scheduleRetry(item.copy(attempts = item.attempts + 1), delay)
                } else {
                    dropped.incrementAndGet()
                    markState(item, if (item.messageId == null) "FAILED" else "UPDATE_FAILED")
                    if (item.messageId != null) {
                        item.message.incident?.let { onUpdateFailed(it.incidentId, destination.id) }
                    }
                }
            }
        }
    }

    private fun scheduleRetry(item: Queued, delayMs: Long) {
        Thread({
            try {
                Thread.sleep(delayMs.coerceAtMost(30_000))
                enqueue(item, critical = true)
            } catch (_: InterruptedException) {
            }
        }, "lazz-diagnostics-retry").apply { isDaemon = true }.start()
    }

    private fun withinRateLimit(
        destination: DiscordDestination,
        state: DestinationState,
        now: Long
    ): Boolean {
        val settings = config()
        val global = settings.discordRateLimit
        if (!global.enabled) return true

        if (destination.minimumIntervalSeconds > 0 &&
            now - state.lastSentAt < destination.minimumIntervalSeconds * 1_000
        ) return false

        val reset = now - state.windowStart >= 60_000
        val windowStart = if (reset) now else state.windowStart
        val count = if (reset) 0 else state.windowCount
        if (count >= destination.maximumMessagesPerMinute) return false

        perDestination[destination.id] = state.copy(
            windowStart = windowStart,
            windowCount = count + 1
        )
        return true
    }

    private fun eligibleDestinations(
        settings: DiagnosticsConfig,
        incident: DiagnosticSnapshot,
        kind: NotificationKind
    ): List<DiscordDestination> {
        val notifications = settings.discordNotifications
        val enabledByKind = when (kind) {
            NotificationKind.NEW -> notifications.newIncidents
            NotificationKind.ESCALATION -> notifications.severityEscalation
            NotificationKind.RESOLVED -> notifications.resolvedIncidents
            NotificationKind.RECOVERY -> notifications.recovery
            NotificationKind.SUMMARY -> notifications.summaries
            NotificationKind.UPDATE -> true
            NotificationKind.STARTUP -> notifications.startup
            NotificationKind.SHUTDOWN -> notifications.shutdown
            NotificationKind.TEST -> true
        }
        if (!enabledByKind) return emptyList()

        return settings.destinations.filter { destination ->
            if (!destination.enabled || !destination.configured) return@filter false
            if (incident.severity !in destination.severities) return@filter false
            if (destination.includeModules.isNotEmpty() &&
                incident.moduleId?.lowercase() !in destination.includeModules
            ) return@filter false
            if (incident.moduleId?.lowercase() in destination.excludeModules) return@filter false
            if (destination.includeServices.isNotEmpty() &&
                incident.service?.lowercase() !in destination.includeServices
            ) return@filter false
            if (incident.service?.lowercase() in destination.excludeServices) return@filter false
            true
        }
    }

    private fun markState(item: Queued, state: String) {
        item.message.incident?.let { onState(it.incidentId, state) }
    }

    private fun titleFor(kind: NotificationKind, incident: DiagnosticSnapshot): String {
        return when (kind) {
            NotificationKind.NEW -> "${incident.severity.name} - ${incident.shortId}"
            NotificationKind.ESCALATION -> "Severity increased - ${incident.shortId}"
            NotificationKind.RESOLVED -> "Resolved - ${incident.shortId}"
            NotificationKind.RECOVERY -> "Recovered - ${incident.shortId}"
            NotificationKind.SUMMARY -> "Incident summary - ${incident.shortId}"
            NotificationKind.UPDATE -> "Updated - ${incident.shortId}"
            else -> "${incident.severity.name} - ${incident.shortId}"
        }
    }

    private fun bodyFor(kind: NotificationKind, incident: DiagnosticSnapshot): String {
        return when (kind) {
            NotificationKind.RECOVERY -> "The reported condition is healthy again."
            NotificationKind.RESOLVED -> "The incident was marked resolved by an administrator."
            NotificationKind.SUMMARY ->
                "Occurrences: ${incident.occurrences}\nLast seen: ${Instant.ofEpochMilli(incident.lastSeenAt)}"
            NotificationKind.UPDATE ->
                "Occurrences: ${incident.occurrences}\nLast seen: ${Instant.ofEpochMilli(incident.lastSeenAt)}"
            else -> incident.message
        }
    }

    override fun close() {
        running.set(false)
        thread.interrupt()
        thread.join(5_000)
    }
}
