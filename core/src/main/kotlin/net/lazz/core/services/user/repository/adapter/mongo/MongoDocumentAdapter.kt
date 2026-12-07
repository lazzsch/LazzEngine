package net.lazz.core.services.user.repository.adapter.mongo

import net.lazz.core.services.user.repository.adapter.DataDocument
import net.lazz.core.services.user.repository.adapter.DataDocumentPaths
import org.bson.Document
import org.bson.types.ObjectId

class MongoDocumentAdapter(
    private val document: Document
) : DataDocument {

    override fun getString(key: String): String? = DataDocumentPaths.get(document, key) as? String

    override fun getBoolean(key: String): Boolean? = DataDocumentPaths.get(document, key) as? Boolean

    override fun get(key: String): Any? = DataDocumentPaths.get(document, key)

    override fun set(key: String, value: Any?) {
        DataDocumentPaths.set(document, key, value)
    }

    override fun toMap(): Map<String, Any?> = document

    override fun getObjectId(key: String): String? {
        val value = get(key)
        return when (value) {
            is ObjectId -> value.toHexString()
            else -> value?.toString()
        }
    }
}
