package net.lazz.core.services.database.driver.file

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread

class FileDatabaseEngine(
    private val folder: File
) {

    private val gson = Gson()

    private val cache = ConcurrentHashMap<String, MutableMap<String, Any?>>()
    private val writeQueue = ConcurrentLinkedQueue<Pair<String, Map<String, Any?>>>()

    init {
        if (!folder.exists()) folder.mkdirs()
        startWriter()
    }

    fun load(id: String): MutableMap<String, Any?>? {

        cache[id]?.let { return it }

        val file = File(folder, "$id.json")
        if (!file.exists()) return null

        val type = object : TypeToken<MutableMap<String, Any?>>() {}.type
        val map: MutableMap<String, Any?> =
            gson.fromJson(file.readText(), type) ?: mutableMapOf()

        cache[id] = map
        return map
    }

    fun save(id: String, data: Map<String, Any?>) {
        cache[id] = data.toMutableMap()
        writeQueue.add(id to data)
    }

    fun invalidate(id: String) {
        cache.remove(id)
    }

    fun findBy(field: String, value: Any): MutableMap<String, Any?>? {
        cache.values.forEach {
            if (it[field] == value) return it
        }
        return null
    }

    private fun startWriter() {
        thread(start = true, isDaemon = true) {

            while (true) {

                while (writeQueue.isNotEmpty()) {
                    val (id, map) = writeQueue.poll()

                    val file = File(folder, "$id.json")
                    file.writeText(gson.toJson(map))
                }

                Thread.sleep(50)
            }
        }
    }

    fun flush() {
        while (writeQueue.isNotEmpty()) {
            val (id, map) = writeQueue.poll()
            val file = File(folder, "$id.json")
            file.writeText(gson.toJson(map))
        }
    }
}
