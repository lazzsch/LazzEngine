package net.lazz.core.services.database.driver.mongo.listener

import com.mongodb.client.MongoCollection
import com.mongodb.client.model.changestream.ChangeStreamDocument
import com.mongodb.client.model.changestream.OperationType
import net.lazz.core.event.EventBus
import net.lazz.core.services.database.DatabaseService
import net.lazz.core.services.database.driver.mongo.listener.event.MongoDocumentUpdateEvent
import org.bson.Document
import org.bson.types.ObjectId
import java.util.concurrent.Executors

class MongoChangeListener(
    private val service: DatabaseService,
    private val collection: MongoCollection<Document>,
) {

    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var running = false

    fun start() {
        if (running) {
            service.log.debug(" [MongoListener] Already running.")
            return
        }

        running = true
        executor.execute { runListener() }

        service.log.info((" [MongoListener] Started."))
    }

    private fun runListener() {
        while (running) {
            try {
                val stream = collection.watch().iterator()

                try {
                    while (running && stream.hasNext()) {
                        val change = stream.next()
                        handle(change)
                    }
                } finally {
                    stream.close()
                }

            } catch (ex: Exception) {
                service.log.error(" [MongoListener] Error: ${ex.message}")
                ex.printStackTrace()
                Thread.sleep(2000)
            }
        }
    }

    fun stop() {
        if (!running) return

        running = false
        executor.shutdownNow()

        service.log.info(" [MongoListener] Stopped.")
    }

    private fun handle(change: ChangeStreamDocument<Document>) {

        if (change.operationType != OperationType.UPDATE) return

        val objectId: ObjectId = change.documentKey
            ?.getObjectId("_id")
            ?.value ?: return

        val updatedFields = change.updateDescription
            ?.updatedFields
            ?.entries
            ?.associate { it.key to it.value }
            ?: emptyMap()

        if (updatedFields.isEmpty()) return

        EventBus().call(
            MongoDocumentUpdateEvent(
                collection = collection.namespace.collectionName,
                documentId = objectId,
                updatedFields = updatedFields
            )
        )

        service.log.debug(" [MongoListener] Update: $objectId fields=${updatedFields.keys}")
    }
}