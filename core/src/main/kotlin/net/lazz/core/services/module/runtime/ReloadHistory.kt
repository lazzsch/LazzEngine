package net.lazz.core.services.module.runtime

import java.util.ArrayDeque

enum class ReloadOutcome {
    SUCCESS,
    FAILED,
    ROLLED_BACK,
    ROLLBACK_FAILED,
    REJECTED
}

data class ReloadRecord(
    val target: String,
    val strategy: ReloadStrategy,
    val affected: List<String>,
    val outcome: ReloadOutcome,
    val startedAt: Long,
    val durationMs: Long,
    val error: String? = null,
    val rollbackError: String? = null
)

/**
 * Bounded in-memory reload history for `/lazz modules diagnose <id>` and health.
 * It intentionally keeps plain strings, never module objects.
 */
class ReloadHistory(private val limit: Int = 100) {
    private val lock = Any()
    private val records = ArrayDeque<ReloadRecord>()

    fun record(record: ReloadRecord) {
        synchronized(lock) {
            records.addLast(record)
            while (records.size > limit) records.removeFirst()
        }
    }

    fun all(): List<ReloadRecord> = synchronized(lock) { records.toList() }

    fun forModule(moduleId: String): List<ReloadRecord> {
        val normalized = moduleId.lowercase()
        return synchronized(lock) {
            records.filter {
                it.target.lowercase() == normalized ||
                    it.affected.any { affected -> affected.equals(moduleId, ignoreCase = true) }
            }
        }
    }

    fun lastFor(moduleId: String): ReloadRecord? = forModule(moduleId).lastOrNull()

    fun clear() {
        synchronized(lock) { records.clear() }
    }
}
