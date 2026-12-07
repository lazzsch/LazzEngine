package net.lazz.core.services.user.repository.adapter

interface DataDocument {

    // ================= GETTERS =================

    fun get(key: String): Any?

    fun getString(key: String): String? =
        get(key) as? String

    fun getInt(key: String): Int? =
        when (val value = get(key)) {
            is Int -> value
            is Number -> value.toInt()
            else -> null
        }

    fun getLong(key: String): Long? =
        when (val value = get(key)) {
            is Long -> value
            is Number -> value.toLong()
            else -> null
        }

    fun getDouble(key: String): Double? =
        when (val value = get(key)) {
            is Double -> value
            is Number -> value.toDouble()
            else -> null
        }

    fun getBoolean(key: String): Boolean? =
        get(key) as? Boolean

    fun getMap(key: String): Map<String, Any?>? =
        get(key) as? Map<String, Any?>

    fun getList(key: String): List<Any?>? =
        get(key) as? List<Any?>

    // ================= SET =================

    fun set(key: String, value: Any?)

    // ================= UTILS =================

    fun contains(key: String): Boolean =
        get(key) != null

    fun remove(key: String) {
        set(key, null)
    }

    fun toMap(): Map<String, Any?>

    fun getObjectId(key: String): String? {
        return get(key)?.toString()
    }
}