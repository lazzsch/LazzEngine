package net.lazz.core.services.user.repository.adapter.file

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import net.lazz.core.services.user.repository.adapter.DataDocument
import net.lazz.core.services.user.repository.adapter.DataDocumentPaths

class FileDocumentAdapter(
    private val map: MutableMap<String, Any?>
) : DataDocument {

    override fun getString(key: String): String? = DataDocumentPaths.get(map, key) as? String

    override fun getBoolean(key: String): Boolean? = DataDocumentPaths.get(map, key) as? Boolean

    override fun get(key: String): Any? = DataDocumentPaths.get(map, key)

    override fun set(key: String, value: Any?) {
        DataDocumentPaths.set(map, key, value)
    }

    override fun toMap(): Map<String, Any?> = map

    companion object {
        private val gson = Gson()

        fun fromJson(json: String): FileDocumentAdapter {
            val type = object : TypeToken<MutableMap<String, Any?>>() {}.type
            val map: MutableMap<String, Any?> = gson.fromJson(json, type) ?: mutableMapOf()
            return FileDocumentAdapter(map)
        }

        fun toJson(map: Map<String, Any?>): String {
            return gson.toJson(map)
        }
    }
}
