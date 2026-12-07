package net.lazz.core.services.database.driver.mongo.listener.event

import net.lazz.core.event.Event
import org.bson.types.ObjectId

class MongoDocumentUpdateEvent(
    val collection: String,
    val documentId: ObjectId,
    val updatedFields: Map<String, Any?>
) : Event()