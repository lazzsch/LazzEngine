package net.lazz.core.services.module.runtime

/**
 * Explicit contract for modules that want to survive a hot reload.
 *
 * The snapshot must contain only plain, loader-independent data. The engine validates
 * this before storing and never keeps a reference to an object created by the old
 * class loader.
 */
interface StatefulModule {
    val statePolicy: net.lazz.api.module.state.ModuleStatePolicy
        get() = net.lazz.api.module.state.ModuleStatePolicy.STRICT

    fun exportState(): ModuleStateSnapshot

    fun restoreState(snapshot: ModuleStateSnapshot) {}
}

class ModuleStateSnapshot(
    val schemaVersion: Int,
    data: Map<String, Any?>,
    val id: String = java.util.UUID.randomUUID().toString()
) {
    val data: Map<String, Any?> = net.lazz.api.module.state.SnapshotData.copy(data)
    /** Compatibility constructor for modules compiled before snapshot IDs. */
    constructor(schemaVersion: Int, data: Map<String, Any?>) :
        this(schemaVersion, data, java.util.UUID.randomUUID().toString())
    init {
        require(schemaVersion > 0) { "Snapshot schema version must be positive" }
    }

    fun <T> get(key: String, type: Class<T>): T? {
        val value = data[key] ?: return null
        return if (type.isInstance(value)) {
            @Suppress("UNCHECKED_CAST")
            type.cast(value)
        } else {
            null
        }
    }

    companion object {
        val EMPTY = ModuleStateSnapshot(1, emptyMap())
    }
}

object SnapshotValidator {

    @Volatile
    var limits = net.lazz.api.module.state.SnapshotData.Limits()

    fun copy(data: Map<String, Any?>): Map<String, Any?> =
        net.lazz.api.module.state.SnapshotData.copy(data, limits)

    fun validate(data: Map<String, Any?>) {
        copy(data)
    }

    private fun validateValue(path: String, value: Any?) {
        when (value) {
            null, is String, is Boolean, is Byte, is Short, is Int, is Long,
            is Float, is Double, is Char -> Unit
            is Map<*, *> -> value.forEach { (key, entry) ->
                require(key is String) { "Snapshot map at '$path' must use String keys" }
                validateValue("$path.$key", entry)
            }
            is Iterable<*> -> value.forEachIndexed { index, entry ->
                validateValue("$path[$index]", entry)
            }
            is Array<*> -> value.forEachIndexed { index, entry ->
                validateValue("$path[$index]", entry)
            }
            is ByteArray, is ShortArray, is IntArray, is LongArray,
            is FloatArray, is DoubleArray, is CharArray, is BooleanArray -> Unit
            else -> throw IllegalArgumentException(
                "Snapshot value at '$path' is not loader-independent: ${value.javaClass.name}"
            )
        }
    }
}
