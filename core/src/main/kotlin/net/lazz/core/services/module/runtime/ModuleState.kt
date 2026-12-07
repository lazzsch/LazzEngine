package net.lazz.core.services.module.runtime

import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicLong

/**
 * Authoritative lifecycle states for a module.
 *
 * The state machine is intentionally explicit: the old implementation inferred state
 * from several concurrent maps, which made partial failures impossible to diagnose.
 */
enum class ModuleState {
    DISCOVERED,
    VALIDATING,
    LOADING,
    LOADED,
    ENABLING,
    ENABLED,
    QUIESCING,
    DISABLING,
    DISABLED,
    UNLOADING,
    UNLOADED,
    FAILED;

    fun canTransitionTo(next: ModuleState): Boolean = next in allowedTargets()

    fun isOperational(): Boolean = this == ENABLED

    fun isTerminal(): Boolean = this == UNLOADED

    private fun allowedTargets(): Set<ModuleState> = when (this) {
        DISCOVERED -> setOf(VALIDATING, FAILED, UNLOADING, UNLOADED)
        VALIDATING -> setOf(LOADING, FAILED, DISCOVERED)
        LOADING -> setOf(LOADED, FAILED)
        LOADED -> setOf(ENABLING, UNLOADING, DISABLING, FAILED)
        ENABLING -> setOf(ENABLED, FAILED, DISABLING)
        ENABLED -> setOf(QUIESCING, DISABLING, UNLOADING, FAILED)
        QUIESCING -> setOf(DISABLING, ENABLED, FAILED)
        DISABLING -> setOf(DISABLED, FAILED)
        DISABLED -> setOf(ENABLING, UNLOADING, FAILED)
        UNLOADING -> setOf(UNLOADED, FAILED)
        UNLOADED -> setOf(VALIDATING, DISCOVERED)
        FAILED -> setOf(UNLOADING, DISABLED, VALIDATING, DISCOVERED)
    }
}

class InvalidModuleTransitionException(
    val moduleId: String,
    val from: ModuleState,
    val to: ModuleState
) : IllegalStateException("Module '$moduleId' cannot transition from $from to $to")

data class LifecycleEvent(
    val from: ModuleState,
    val to: ModuleState,
    val at: Long,
    val reason: String? = null
)

/**
 * Per-module lifecycle guard. All mutations are serialized; readers see a volatile
 * snapshot. A module that failed keeps the original cause for diagnostics.
 */
class ModuleLifecycle(
    val moduleId: String,
    initial: ModuleState = ModuleState.DISCOVERED
) {
    private val lock = Any()
    private val history = ArrayDeque<LifecycleEvent>()
    private val generationCounter = AtomicLong(0)

    @Volatile
    private var current: ModuleState = initial

    @Volatile
    private var lastError: String? = null

    @Volatile
    private var lastTransitionAt: Long = System.currentTimeMillis()

    @Volatile
    private var loadTimeMs: Long = -1

    val state: ModuleState
        get() = current

    val generation: Long
        get() = generationCounter.get()

    fun snapshot(): ModuleLifecycleSnapshot = ModuleLifecycleSnapshot(
        moduleId = moduleId,
        state = current,
        generation = generationCounter.get(),
        lastError = lastError,
        lastTransitionAt = lastTransitionAt,
        loadTimeMs = loadTimeMs,
        history = synchronized(lock) { history.toList() }
    )

    fun transition(next: ModuleState, reason: String? = null): ModuleState {
        synchronized(lock) {
            val from = current

            if (from == next) {
                return from
            }

            if (!from.canTransitionTo(next)) {
                throw InvalidModuleTransitionException(moduleId, from, next)
            }

            current = next
            lastTransitionAt = System.currentTimeMillis()

            if (next == ModuleState.FAILED) {
                lastError = reason ?: lastError
            }

            if (next == ModuleState.UNLOADED) {
                lastError = null
            }

            history.addLast(LifecycleEvent(from, next, lastTransitionAt, reason))
            while (history.size > HISTORY_LIMIT) {
                history.removeFirst()
            }

            return next
        }
    }

    fun tryTransition(next: ModuleState, reason: String? = null): Boolean {
        return try {
            transition(next, reason)
            true
        } catch (_: InvalidModuleTransitionException) {
            false
        }
    }

    fun fail(reason: String) {
        synchronized(lock) {
            val from = current
            if (from == ModuleState.FAILED) {
                lastError = reason
                lastTransitionAt = System.currentTimeMillis()
                return
            }
            current = ModuleState.FAILED
            lastError = reason
            lastTransitionAt = System.currentTimeMillis()
            history.addLast(LifecycleEvent(from, ModuleState.FAILED, lastTransitionAt, reason))
            while (history.size > HISTORY_LIMIT) {
                history.removeFirst()
            }
        }
    }

    fun markLoadTime(durationMs: Long) {
        loadTimeMs = durationMs
    }

    fun clearError() {
        lastError = null
    }

    fun nextGeneration(): Long = generationCounter.incrementAndGet()

    companion object {
        private const val HISTORY_LIMIT = 32
    }
}

data class ModuleLifecycleSnapshot(
    val moduleId: String,
    val state: ModuleState,
    val generation: Long,
    val lastError: String?,
    val lastTransitionAt: Long,
    val loadTimeMs: Long,
    val history: List<LifecycleEvent>
)
