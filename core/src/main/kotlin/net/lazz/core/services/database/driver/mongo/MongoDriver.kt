package net.lazz.core.services.database.driver.mongo

import net.lazz.core.services.database.DatabaseService
import net.lazz.core.services.database.driver.DatabaseDriver
import net.lazz.core.services.database.driver.mongo.connect.MongoConnection
import net.lazz.core.services.database.driver.mongo.health.MongoHealthChecker
import net.lazz.core.services.database.driver.mongo.listener.MongoChangeListener
import net.lazz.core.services.task.TaskService
import net.lazz.core.services.user.repository.adapter.mongo.MongoCollectionAdapter

class MongoDriver(
    private val service: DatabaseService,
    private val taskService: TaskService,
    private val connection: MongoConnection,
    private val databaseName: String
) : DatabaseDriver {

    private var listener: MongoChangeListener? = null
    private var healthChecker: MongoHealthChecker? = null

    override fun connect() {

        service.log.info(" [MongoDriver] Connecting...")

        connection.connect()

        if (!connection.isConnected()) {
            service.log.error(" [MongoDriver] Connection failed")
            return
        }

        service.log.info(" [MongoDriver] Connected")

        // health checker
        healthChecker = MongoHealthChecker(
            service,
            connection,
            taskService
        ) { service.log.info(" [MongoHealth] Running post-reconnect tasks") }
        healthChecker!!.start()

        val rawCollection = connection
            .getDatabase(databaseName)
            .getCollection("users")

        listener = MongoChangeListener(service, rawCollection)
        listener!!.start()
    }

    override fun disconnect() {

        service.log.info(" [MongoDriver] Disconnected")

        listener?.stop()
        healthChecker?.stop()

        connection.close()
    }

    override fun isConnected(): Boolean {
        return connection.isConnected()
    }

    override fun getCollection(name: String): Any {
        val collection = connection.getDatabase(databaseName).getCollection(name)
        return MongoCollectionAdapter(collection)
    }
}