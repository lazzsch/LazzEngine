package net.lazz.core.util

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class Cache<T>(
    private val ttlMillis: Long? = null, // null = sem expiração
    private val maxSize: Int? = null // null = sem limite
) {

    private data class CacheEntry<T>(
        val value: T,
        val createdAt: Long
    )

    private val cache = ConcurrentHashMap<UUID, CacheEntry<T>>()

    fun put(key: UUID, value: T) {
        if (maxSize != null && cache.size >= maxSize) {
            removeOldest()
        }

        cache[key] = CacheEntry(value, System.currentTimeMillis())
    }

    operator fun get(key: UUID): T? {
        val entry = cache[key] ?: return null

        if (isExpired(entry)) {
            cache.remove(key)
            return null
        }

        return entry.value
    }

    fun getOrPut(key: UUID, defaultValue: () -> T): T {
        val existing = this[key]
        if (existing != null) return existing

        val newValue = defaultValue()
        put(key, newValue)
        return newValue
    }

    fun contains(key: UUID): Boolean {
        return this[key] != null
    }

    fun remove(key: UUID) {
        cache.remove(key)
    }

    fun clear() {
        cache.clear()
    }

    fun values(): List<T> {
        return cache.entries.mapNotNull {
            val entry = it.value
            if (!isExpired(entry)) entry.value else null
        }
    }

    fun getAll(): Map<UUID, T> {
        return cache.mapNotNull { (key, entry) ->
            if (!isExpired(entry)) key to entry.value else null
        }.toMap()
    }

    fun cleanup() {
        if (ttlMillis == null) return

        val now = System.currentTimeMillis()
        cache.entries.removeIf { (_, entry) ->
            now - entry.createdAt > ttlMillis
        }
    }

    private fun isExpired(entry: CacheEntry<T>): Boolean {
        val ttl = ttlMillis ?: return false
        return System.currentTimeMillis() - entry.createdAt > ttl
    }

    private fun removeOldest() {
        val oldest = cache.minByOrNull { it.value.createdAt } ?: return
        cache.remove(oldest.key)
    }

    fun size(): Int = cache.size
}