package net.lazz.core.services.file.adapter

import com.google.gson.*
import net.lazz.core.Core
import java.io.File
import java.io.InputStreamReader

class JsonAdapter(
    private val name: String,
    private val plugin: Core,
    private val gson: Gson
) : FileAdapter<JsonObject> {

    private var json: JsonObject = JsonObject()

    private val prefix = "[JsonAdapter:$name]"

    override fun load(file: File) {
        try {
            plugin.debug("$prefix Loading")

            if (!file.exists()) {
                plugin.debug("$prefix File does not exist, creating default")

                file.parentFile.mkdirs()
                plugin.saveResource(name, false)
            }

            file.reader().use {
                json = gson.fromJson(it, JsonObject::class.java) ?: JsonObject()
            }

            plugin.getResource(name)?.use {
                val def = gson.fromJson(InputStreamReader(it), JsonObject::class.java)
                merge(def, json)
            }

        } catch (e: Exception) {
            plugin.logger.severe("$prefix Error loading JSON: ${e.message}")
            e.printStackTrace()
        }
    }

    override fun save(file: File) {
        try {
            plugin.debug("$prefix Saving")

            file.writeText(gson.toJson(json))

        } catch (e: Exception) {
            plugin.logger.severe("$prefix Error saving JSON: ${e.message}")
            e.printStackTrace()
        }
    }

    override fun get(): JsonObject = json

    private fun merge(from: JsonObject, to: JsonObject) {
        for ((key, value) in from.entrySet()) {
            if (!to.has(key)) {
                to.add(key, value)
            } else if (value.isJsonObject && to.get(key).isJsonObject) {
                merge(value.asJsonObject, to.getAsJsonObject(key))
            }
        }
    }
}
