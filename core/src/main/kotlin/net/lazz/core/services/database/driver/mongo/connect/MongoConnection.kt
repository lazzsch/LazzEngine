package net.lazz.core.services.database.driver.mongo.connect

import com.mongodb.client.MongoClient
import com.mongodb.client.MongoClients
import com.mongodb.client.MongoDatabase
import net.lazz.core.services.database.DatabaseService
import java.util.concurrent.atomic.AtomicBoolean

class MongoConnection(private val service: DatabaseService, private val uri: String) {

    @Volatile
    private var client: MongoClient? = null

    private val databases = mutableMapOf<String, MongoDatabase>()
    private val connected = AtomicBoolean(false)

    fun connect() {
        try {
            client = MongoClients.create(uri)
            client!!.listDatabaseNames().first()
            connected.set(true)
        } catch (ex: Exception) {
            connected.set(false)
            service.log.error(" [Mongo] Connection failed: ${ex.message}")
        }
    }

    fun reconnect() {
        close()
        connect()
    }

    fun isConnected(): Boolean {
        return connected.get()
    }

    fun getDatabase(name: String): MongoDatabase {
        val current = client ?: throw IllegalStateException("Mongo client not configured: $name")

        return databases.getOrPut(name) {
            current.getDatabase(name)
        }
    }

    fun checkConnection(): Boolean {
        return try {
            client?.listDatabaseNames()?.first()
            connected.set(true)
            true
        } catch (_: Exception) {
            connected.set(false)
            false
        }
    }

    fun close() {
        try {
            client?.close()
        } catch (_: Exception) {}

        client = null
        connected.set(false)
        databases.clear()
    }
}