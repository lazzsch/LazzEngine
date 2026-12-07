package net.lazz.core.services.user.repository.adapter.mongo

import com.mongodb.client.MongoCollection
import com.mongodb.client.model.Filters
import net.lazz.core.services.user.repository.adapter.*
import org.bson.Document
import org.bson.types.ObjectId

class MongoCollectionAdapter(
    private val collection: MongoCollection<Document>
) : DataCollection {

    override fun find(id: String): DataDocument? =
        collection.find(Filters.eq("uuid", id)).firstOrNull()?.let { MongoDocumentAdapter(it) }

    override fun findBy(field: String, value: Any): DataDocument? =
        collection.find(Filters.eq(field, value)).firstOrNull()?.let { MongoDocumentAdapter(it) }

    override fun insert(id: String, document: DataDocument) {
        val doc = Document(document.toMap())

        collection.insertOne(doc)
    }

    override fun update(id: String, document: DataDocument) {
        collection.updateOne(
            Filters.eq("uuid", id),
            Document("\$set", document.toMap())
        )
    }

    override fun updateById(id: String, document: DataDocument) {
        collection.updateOne(
            Filters.eq("_id", ObjectId(id)),
            Document("\$set", document.toMap())
        )
    }
}
