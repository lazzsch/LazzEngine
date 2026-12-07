package net.lazz.core.services.database.driver.memory

import net.lazz.core.services.database.driver.DatabaseDriver
import net.lazz.core.services.user.repository.adapter.map.MapCollectionAdapter
import java.util.concurrent.ConcurrentHashMap

class MemoryDriver : DatabaseDriver {

    private val collections = ConcurrentHashMap<String, MutableMap<String, MutableMap<String, Any?>>>()

    override fun connect() {}

    override fun disconnect() {
        collections.clear()
    }

    override fun isConnected(): Boolean = true

    override fun getCollection(name: String): Any {
        val map = collections.computeIfAbsent(name) {
            ConcurrentHashMap<String, MutableMap<String, Any?>>()
        }

        return MapCollectionAdapter(map)
    }
}