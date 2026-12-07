package net.lazz.api.module.state

/** Explicit policy for export/restore failures. */
enum class ModuleStatePolicy {
    /** Export or restore failure aborts the reload and triggers rollback. */
    STRICT,

    /** Failures are logged and the module continues. Only for non-critical state. */
    BEST_EFFORT
}

/**
 * Loader-independent snapshot. Only primitive values, strings, lists and maps with
 * string keys are accepted by the engine.
 */
class ModuleStateSnapshot(
    val schemaVersion: Int,
    data: Map<String, Any?>,
    val id: String = java.util.UUID.randomUUID().toString()
) {
    /** A bounded immutable graph of parent-loader values, detached from module objects. */
    val data: Map<String, Any?> = SnapshotData.copy(data)

    constructor(schemaVersion: Int, data: Map<String, Any?>) :
        this(schemaVersion, data, java.util.UUID.randomUUID().toString())

    operator fun component1() = schemaVersion
    operator fun component2() = data
    operator fun component3() = id
    fun copy(
        schemaVersion: Int = this.schemaVersion,
        data: Map<String, Any?> = this.data,
        id: String = this.id
    ) = ModuleStateSnapshot(schemaVersion, data, id)

    override fun equals(other: Any?): Boolean = other is ModuleStateSnapshot &&
        schemaVersion == other.schemaVersion && data == other.data && id == other.id
    override fun hashCode(): Int = 31 * (31 * schemaVersion + data.hashCode()) + id.hashCode()
    override fun toString(): String = "ModuleStateSnapshot(schemaVersion=$schemaVersion, data=$data, id=$id)"
}

/** Copies supported snapshot values into immutable, classloader-neutral collections. */
object SnapshotData {
    data class Limits(val maxDepth: Int = 64, val maxEntries: Int = 100_000, val maxStringChars: Int = 1_000_000)

    @JvmStatic
    @JvmOverloads
    fun copy(source: Map<String, Any?>, limits: Limits = Limits()): Map<String, Any?> {
        require(limits.maxDepth > 0 && limits.maxEntries > 0 && limits.maxStringChars > 0) { "Snapshot limits must be positive" }
        var entries = 0
        var chars = 0L
        val visiting = java.util.IdentityHashMap<Any, Boolean>()

        fun copied(value: Any?, path: String, depth: Int): Any? {
            require(depth <= limits.maxDepth) { "Snapshot exceeds maximum depth ${limits.maxDepth} at '$path'" }
            entries++
            require(entries <= limits.maxEntries) { "Snapshot exceeds maximum entry count ${limits.maxEntries}" }
            return when (value) {
                null, is Boolean, is Byte, is Short, is Int, is Long, is Float, is Double, is Char -> value
                is String -> {
                    chars += value.length
                    require(chars <= limits.maxStringChars) { "Snapshot exceeds maximum string data size" }
                    value
                }
                is Map<*, *> -> {
                    require(visiting.put(value, true) == null) { "Circular snapshot reference at '$path'" }
                    try {
                        val result = LinkedHashMap<String, Any?>()
                        value.forEach { (key, entry) ->
                            require(key is String && key.isNotBlank()) { "Snapshot map at '$path' must use non-blank String keys" }
                            result[key] = copied(entry, "$path.$key", depth + 1)
                        }
                        java.util.Collections.unmodifiableMap(result)
                    } finally { visiting.remove(value) }
                }
                is Iterable<*> -> {
                    require(visiting.put(value, true) == null) { "Circular snapshot reference at '$path'" }
                    try {
                        val result = ArrayList<Any?>()
                        value.forEachIndexed { index, entry -> result += copied(entry, "$path[$index]", depth + 1) }
                        java.util.Collections.unmodifiableList(result)
                    } finally { visiting.remove(value) }
                }
                is Array<*> -> {
                    require(visiting.put(value, true) == null) { "Circular snapshot reference at '$path'" }
                    try {
                        require(value.size <= limits.maxEntries - entries) { "Snapshot exceeds maximum entry count ${limits.maxEntries}" }
                        java.util.Collections.unmodifiableList(value.mapIndexed { i, item -> copied(item, "$path[$i]", depth + 1) })
                    }
                    finally { visiting.remove(value) }
                }
                is ByteArray -> copyValues(value.toList(), path, depth, limits.maxEntries - entries, ::copied)
                is ShortArray -> copyValues(value.toList(), path, depth, limits.maxEntries - entries, ::copied)
                is IntArray -> copyValues(value.toList(), path, depth, limits.maxEntries - entries, ::copied)
                is LongArray -> copyValues(value.toList(), path, depth, limits.maxEntries - entries, ::copied)
                is FloatArray -> copyValues(value.toList(), path, depth, limits.maxEntries - entries, ::copied)
                is DoubleArray -> copyValues(value.toList(), path, depth, limits.maxEntries - entries, ::copied)
                is CharArray -> copyValues(value.toList(), path, depth, limits.maxEntries - entries, ::copied)
                is BooleanArray -> copyValues(value.toList(), path, depth, limits.maxEntries - entries, ::copied)
                else -> throw IllegalArgumentException("Snapshot value at '$path' is not loader-independent: ${value.javaClass.name}")
            }
        }
        val result = LinkedHashMap<String, Any?>()
        source.forEach { (key, value) ->
            require(key.isNotBlank()) { "Snapshot keys must not be blank" }
            result[key] = copied(value, key, 0)
        }
        return java.util.Collections.unmodifiableMap(result)
    }

    private fun copyValues(
        source: List<Any?>,
        path: String,
        depth: Int,
        remaining: Int,
        copy: (Any?, String, Int) -> Any?
    ): List<Any?> {
        require(source.size <= remaining) { "Snapshot exceeds maximum entry count" }
        return java.util.Collections.unmodifiableList(source.mapIndexed { i, item -> copy(item, "$path[$i]", depth + 1) })
    }
}

interface StatefulModule {
    val statePolicy: ModuleStatePolicy
        get() = ModuleStatePolicy.STRICT

    fun exportState(): ModuleStateSnapshot

    fun restoreState(snapshot: ModuleStateSnapshot)
}
