package net.lazz.core.services.module.runtime

import java.util.LinkedHashMap
import java.util.Locale
import kotlin.reflect.KClass
import java.util.concurrent.CompletionStage

enum class ServiceState {
    AVAILABLE,
    QUIESCING,
    UNAVAILABLE
}

class ServiceUnavailableException(message: String) : IllegalStateException(message)

data class ServiceInfo(
    val contract: String,
    val implementation: String,
    val owner: String,
    val version: String,
    val generation: Long,
    val state: ServiceState,
    val activeLeases: Int,
    val dependents: List<String>
)

private class ServiceRecord<T : Any>(
    val contract: Class<*>,
    val instance: T,
    val owner: String,
    val version: String,
    val generation: Long
) {
    var state: ServiceState = ServiceState.AVAILABLE
    var activeLeases: Int = 0
}

/**
 * Typed service registry.
 *
 * A service is keyed by its public contract class and carries the owning module,
 * version and load generation. A consumer may only resolve a service when it declares
 * the owner as a dependency (enforced through [dependencyCheck]) and the owner is in
 * the AVAILABLE state.
 *
 * Quiescence is cooperative: `require` fails while an owner is QUIESCING, and
 * `withLease` waits for in-flight operations before a reload swaps the implementation.
 */
class ModuleServiceRegistry {

    private val lock = java.lang.Object()
    private val records = LinkedHashMap<Class<*>, ServiceRecord<*>>()
    private val retiredOwners = mutableSetOf<String>()

    /**
     * Returns true when [consumer] is allowed to use a service owned by [owner].
     * The module manager wires this to the dependency graph.
     */
    @Volatile
    var dependencyCheck: ((consumer: String, owner: String) -> Boolean)? = null

    fun <T : Any> register(
        contract: Class<T>,
        instance: T,
        owner: String,
        version: String,
        generation: Long
    ) {
        require(java.lang.reflect.Modifier.isPublic(contract.modifiers)) {
            "Service contract ${contract.name} must be public"
        }

        val normalizedOwner = owner.lowercase(Locale.ROOT)

        synchronized(lock) {
            retiredOwners.remove(normalizedOwner)

            val existing = records[contract]

            if (existing != null && existing.owner != normalizedOwner) {
                throw IllegalStateException(
                    "Service contract ${contract.name} is already owned by '${existing.owner}' " +
                        "(generation ${existing.generation}); cannot register it for '$normalizedOwner'"
                )
            }

            if (existing != null && existing.activeLeases > 0) {
                throw IllegalStateException(
                    "Service contract ${contract.name} still has ${existing.activeLeases} active lease(s); " +
                        "refusing to replace generation ${existing.generation}"
                )
            }

            records[contract] = ServiceRecord(
                contract = contract,
                instance = instance,
                owner = normalizedOwner,
                version = version,
                generation = generation
            )
            lock.notifyAll()
        }
    }

    fun <T : Any> register(
        contract: KClass<T>,
        instance: T,
        owner: String,
        version: String,
        generation: Long
    ) = register(contract.java, instance, owner, version, generation)

    fun unregisterOwner(owner: String) {
        val normalized = owner.lowercase(Locale.ROOT)
        synchronized(lock) {
            retiredOwners.add(normalized)

            records.entries.removeIf { (_, record) ->
                record.owner == normalized && record.activeLeases == 0
            }

            records.values
                .filter { it.owner == normalized }
                .forEach { it.state = ServiceState.UNAVAILABLE }

            lock.notifyAll()
        }
    }

    fun <T : Any> getOrNull(contract: KClass<T>, consumer: String? = null): T? {
        return getOrNull(contract.java, consumer)
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getOrNull(contract: Class<T>, consumer: String? = null): T? {
        synchronized(lock) {
            val record = records[contract] as? ServiceRecord<T> ?: return null
            if (!canUse(record, consumer)) return null
            return record.instance
        }
    }

    fun <T : Any> require(contract: KClass<T>, consumer: String? = null): T {
        return require(contract.java, consumer)
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> require(contract: Class<T>, consumer: String? = null): T {
        synchronized(lock) {
            val record = records[contract] as? ServiceRecord<T>
                ?: throw ServiceUnavailableException(
                    "Service ${contract.name} is not registered" +
                        (consumer?.let { " (consumer: $it)" } ?: "")
                )

            if (!canUse(record, consumer)) {
                throw ServiceUnavailableException(
                    "Service ${contract.name} owned by '${record.owner}' is not available " +
                        "to consumer '${consumer ?: "<internal>"}' (state=${record.state})"
                )
            }

            return record.instance
        }
    }

    /**
     * Runs [block] while holding a lease. A reload waits for all leases of the affected
     * owners, which prevents an implementation being closed mid-call.
     */
    fun <T : Any, R> withLease(contract: Class<T>, consumer: String? = null, block: (T) -> R): R {
        val record = acquire(contract, consumer)
        try {
            @Suppress("UNCHECKED_CAST")
            return block(record.instance as T)
        } finally {
            release(record)
        }
    }

    fun <T : Any, R> withLease(contract: KClass<T>, consumer: String? = null, block: (T) -> R): R {
        return withLease(contract.java, consumer, block)
    }

    /** Keeps the lease until the actual returned asynchronous operation completes. */
    fun <T : Any, R> withLeaseAsync(
        contract: Class<T>,
        consumer: String? = null,
        block: (T) -> CompletionStage<R>
    ): CompletionStage<R> {
        val record = acquire(contract, consumer)
        val work = try {
            @Suppress("UNCHECKED_CAST")
            block(record.instance as T)
        } catch (failure: Throwable) {
            release(record)
            throw failure
        }
        return try {
            work.whenComplete { _, _ -> release(record) }
        } catch (failure: Throwable) {
            // A non-conforming CompletionStage may throw while registering completion.
            // Keep the lease until completion where possible; otherwise release and fail.
            release(record)
            throw failure
        }
    }

    /**
     * Moves every service owned by [owners] to QUIESCING, then waits until in-flight
     * leases finish. Returns false when the timeout expires.
     */
    fun quiesce(owners: Set<String>, timeoutMs: Long): QuiesceReport {
        val normalized = owners.map { it.lowercase(Locale.ROOT) }.toSet()
        val start = System.currentTimeMillis()

        synchronized(lock) {
            records.values.filter { it.owner in normalized }.forEach {
                it.state = ServiceState.QUIESCING
            }
            lock.notifyAll()

            while (true) {
                val active = records.values
                    .filter { it.owner in normalized && it.activeLeases > 0 }

                if (active.isEmpty()) {
                    return QuiesceReport(
                        success = true,
                        waitedMs = System.currentTimeMillis() - start,
                        remaining = emptyList()
                    )
                }

                val remainingMs = timeoutMs - (System.currentTimeMillis() - start)
                if (remainingMs <= 0) {
                    return QuiesceReport(
                        success = false,
                        waitedMs = System.currentTimeMillis() - start,
                        remaining = active.map { it.contract.name to it.activeLeases }
                    )
                }

                try {
                    lock.wait(remainingMs)
                } catch (ex: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return QuiesceReport(
                        success = false,
                        waitedMs = System.currentTimeMillis() - start,
                        remaining = active.map { it.contract.name to it.activeLeases }
                    )
                }
            }
        }
    }

    fun resume(owners: Set<String>) {
        val normalized = owners.map { it.lowercase(Locale.ROOT) }.toSet()
        synchronized(lock) {
            records.values
                .filter { it.owner in normalized && it.state == ServiceState.QUIESCING }
                .forEach { it.state = ServiceState.AVAILABLE }
            lock.notifyAll()
        }
    }

    fun setState(owner: String, state: ServiceState) {
        val normalized = owner.lowercase(Locale.ROOT)
        synchronized(lock) {
            records.values.filter { it.owner == normalized }.forEach { it.state = state }
            lock.notifyAll()
        }
    }

    fun hasAvailable(contract: Class<*>): Boolean {
        synchronized(lock) {
            return records[contract]?.state == ServiceState.AVAILABLE
        }
    }

    /** True even when quiescing, so callers never bypass a registered generation. */
    fun isRegistered(contract: Class<*>): Boolean = synchronized(lock) { records.containsKey(contract) }

    fun availableContracts(): Set<String> {
        synchronized(lock) {
            return records.values
                .filter { it.state == ServiceState.AVAILABLE }
                .map { it.contract.name }
                .toSortedSet()
        }
    }

    fun snapshot(): List<ServiceInfo> {
        synchronized(lock) {
            return records.values.map { record ->
                ServiceInfo(
                    contract = record.contract.name,
                    implementation = record.instance.javaClass.name,
                    owner = record.owner,
                    version = record.version,
                    generation = record.generation,
                    state = record.state,
                    activeLeases = record.activeLeases,
                    dependents = dependencyCheck?.let { check ->
                        records.values
                            .map { it.owner }
                            .distinct()
                            .filter { other -> other != record.owner && check(other, record.owner) }
                    }.orEmpty()
                )
            }
        }
    }

    fun snapshotFor(owner: String): List<ServiceInfo> {
        val normalized = owner.lowercase(Locale.ROOT)
        return snapshot().filter { it.owner == normalized }
    }

    fun clear() {
        synchronized(lock) {
            records.clear()
            retiredOwners.clear()
            lock.notifyAll()
        }
    }

    private fun acquire(contract: Class<*>, consumer: String?): ServiceRecord<*> {
        synchronized(lock) {
            val record = records[contract]
                ?: throw ServiceUnavailableException("Service ${contract.name} is not registered")

            if (!canUse(record, consumer)) {
                throw ServiceUnavailableException(
                    "Service ${contract.name} owned by '${record.owner}' is not available " +
                        "to consumer '${consumer ?: "<internal>"}' (state=${record.state})"
                )
            }

            record.activeLeases++
            return record
        }
    }

    private fun release(record: ServiceRecord<*>) {
        synchronized(lock) {
            if (record.activeLeases > 0) {
                record.activeLeases--
            }

            if (record.activeLeases == 0 &&
                record.owner in retiredOwners &&
                records[record.contract] === record
            ) {
                records.remove(record.contract)
            }

            lock.notifyAll()
        }
    }

    private fun canUse(record: ServiceRecord<*>, consumer: String?): Boolean {
        if (record.state != ServiceState.AVAILABLE) return false
        if (consumer == null) return true

        val normalizedConsumer = consumer.lowercase(Locale.ROOT)
        if (normalizedConsumer == record.owner) return true

        return dependencyCheck?.invoke(normalizedConsumer, record.owner) ?: true
    }
}

data class QuiesceReport(
    val success: Boolean,
    val waitedMs: Long,
    val remaining: List<Pair<String, Int>>
)
