package net.lazz.core.services.diagnostics

import com.google.gson.Gson
import com.google.gson.JsonObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Local, append-only JSONL persistence. Each line is a full sanitized snapshot so the
 * latest line for an incident wins on replay. Writes are asynchronous and bounded; a
 * full queue never blocks the game thread and never grows without limit.
 */
class IncidentRepository(
    private val directory: File,
    private val retentionDays: Int,
    private val maximumIncidents: Int,
    private val log: (String, Throwable?) -> Unit
) : AutoCloseable {

    companion object {
        private const val SCHEMA_VERSION = 1
        private const val QUEUE_CAPACITY = 4_096
        private val DAY_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd")
    }

    private val gson = Gson()
    private val queue = ArrayBlockingQueue<PendingWrite>(QUEUE_CAPACITY)
    private val dropped = AtomicLong()
    private val written = AtomicLong()
    private val failed = AtomicLong()
    private val thread = Thread(::writerLoop, "lazz-diagnostics-persistence").apply {
        isDaemon = true
        start()
    }
    @Volatile private var running = true
    @Volatile private var currentDay: String = LocalDate.now(ZoneOffset.UTC).format(DAY_FORMAT)

    private data class PendingWrite(val line: String)

    fun load(): List<IncidentRecord> {
        val latest = LinkedHashMap<String, IncidentRecord>()
        if (!directory.exists()) {
            directory.mkdirs()
            return emptyList()
        }

        directory.listFiles { file -> file.isFile && file.name.endsWith(".jsonl") }
            ?.sortedBy { it.name }
            ?.forEach { file ->
                file.useLines { lines ->
                    lines.forEach { line ->
                        if (line.isBlank()) return@forEach
                        runCatching {
                            val root = gson.fromJson(line, JsonObject::class.java)
                            val payload = if (root.has("record")) root.getAsJsonObject("record") else root
                            val record = gson.fromJson(payload, IncidentRecord::class.java)
                            if (record != null && record.incidentId.isNotBlank()) {
                                val normalized = if (record.notificationRefs == null) {
                                    record.copy(notificationRefs = emptyMap())
                                } else {
                                    record
                                }
                                latest[normalized.incidentId] = normalized
                            }
                        }.onFailure { failure ->
                            log("Skipping corrupt diagnostics line in ${file.name}", failure)
                        }
                    }
                }
            }

        pruneByRetention()
        return latest.values
            .sortedByDescending { it.lastSeenAt }
            .take(maximumIncidents)
    }

    fun persist(record: IncidentRecord) {
        if (!running) return

        val day = LocalDate.now(ZoneOffset.UTC).format(DAY_FORMAT)
        if (day != currentDay) {
            currentDay = day
            pruneByRetention()
        }

        val root = JsonObject().apply {
            addProperty("schema", SCHEMA_VERSION)
            addProperty("writtenAt", Instant.now().toEpochMilli())
            add("record", gson.toJsonTree(record))
        }

        if (!queue.offer(PendingWrite(gson.toJson(root)))) {
            dropped.incrementAndGet()
        }
    }

    fun droppedWrites(): Long = dropped.get()
    fun writtenWrites(): Long = written.get()
    fun failedWrites(): Long = failed.get()
    fun pendingWrites(): Int = queue.size

    fun pruneByRetention() {
        val cutoff = LocalDate.now(ZoneOffset.UTC).minusDays(retentionDays.toLong())
        directory.listFiles { file -> file.isFile && file.name.endsWith(".jsonl") }
            ?.forEach { file ->
                val datePart = file.name.removePrefix("incidents-").removeSuffix(".jsonl")
                val date = runCatching { LocalDate.parse(datePart, DAY_FORMAT) }.getOrNull()
                if (date != null && date.isBefore(cutoff)) {
                    if (!file.delete()) {
                        log("Could not delete expired diagnostics segment ${file.name}", null)
                    }
                }
            }
    }

    private fun writerLoop() {
        while (running || queue.isNotEmpty()) {
            val pending = queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
            try {
                val file = File(directory, "incidents-$currentDay.jsonl")
                file.parentFile?.mkdirs()
                file.appendText(pending.line + "\n", Charsets.UTF_8)
                written.incrementAndGet()
            } catch (failure: Throwable) {
                failed.incrementAndGet()
                // Rate-limited fallback: never recurse into diagnostics.
                if (failed.get() <= 5 || failed.get() % 100L == 0L) {
                    log("Diagnostics persistence write failed (${failed.get()})", failure)
                }
            }
        }
    }

    override fun close() {
        running = false
        thread.join(5_000)
        if (thread.isAlive) {
            thread.interrupt()
        }
        // Give the writer a final chance to drain without blocking shutdown.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (queue.isNotEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
    }
}
