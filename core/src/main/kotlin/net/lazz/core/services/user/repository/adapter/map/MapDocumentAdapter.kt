package net.lazz.core.services.user.repository.adapter.map

import net.lazz.core.services.user.repository.adapter.DataDocument
import net.lazz.core.services.user.repository.adapter.DataDocumentPaths

class MapDocumentAdapter(
    private val map: MutableMap<String, Any?>
) : DataDocument {

    override fun getString(key: String): String? = DataDocumentPaths.get(map, key) as? String

    override fun getBoolean(key: String): Boolean? = DataDocumentPaths.get(map, key) as? Boolean

    override fun get(key: String): Any? = DataDocumentPaths.get(map, key)

    override fun set(key: String, value: Any?) {
        DataDocumentPaths.set(map, key, value)
    }

    override fun toMap(): Map<String, Any?> = map
}
