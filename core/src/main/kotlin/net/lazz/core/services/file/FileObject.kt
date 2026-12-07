package net.lazz.core.services.file

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import net.lazz.core.Core
import net.lazz.core.services.file.adapter.FileAdapter
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.scheduler.BukkitRunnable
import java.io.File

class FileObject<T>(
    private val name: String,
    private val adapter: FileAdapter<T>,
    private val file: File,
    private val plugin: Core
) {

    private val prefix = "[FileObject:$name]"
    @Volatile
    private var invalidated = false

    init {
        plugin.debug("$prefix Initializing and loading file")
        reload()
    }

    // ================= CORE =================

    fun reload(): FileObject<T> {
        if (invalidated) {
            plugin.debug("$prefix Reload skipped (invalidated)")
            return this
        }

        try {
            plugin.debug("$prefix Reload sync")

            file.parentFile?.mkdirs()
            adapter.load(file)

        } catch (ex: Exception) {
            plugin.logger.severe("$prefix Error during reload (sync): ${ex.message}")
            ex.printStackTrace()
        }

        return this
    }

    fun reloadAsync(after: (() -> Unit)? = null): FileObject<T> {
        if (invalidated) {
            plugin.debug("$prefix Reload async skipped (invalidated)")
            after?.let {
                object : BukkitRunnable() {
                    override fun run() {
                        it.invoke()
                    }
                }.runTask(plugin)
            }
            return this
        }

        plugin.debug("$prefix Reload async started")

        object : BukkitRunnable() {
            override fun run() {
                try {
                    if (invalidated) {
                        plugin.debug("$prefix Reload async ignored (invalidated)")
                        return
                    }
                    reload()
                } catch (ex: Exception) {
                    plugin.logger.severe("$prefix Error in reloadAsync: ${ex.message}")
                    ex.printStackTrace()
                }

                after?.let {
                    object : BukkitRunnable() {
                        override fun run() {
                            it.invoke()
                        }
                    }.runTask(plugin)
                }
            }
        }.runTaskAsynchronously(plugin)

        return this
    }

    fun save(): FileObject<T> {
        if (invalidated) {
            plugin.debug("$prefix Save skipped (invalidated)")
            return this
        }

        try {
            plugin.debug("$prefix Save sync")
            adapter.save(file)
        } catch (ex: Exception) {
            plugin.logger.severe("$prefix Error saving (sync): ${ex.message}")
            ex.printStackTrace()
        }
        return this
    }

    fun saveAsync(): FileObject<T> {
        if (invalidated) {
            plugin.debug("$prefix Save async skipped (invalidated)")
            return this
        }

        plugin.debug("$prefix Save async started")

        object : BukkitRunnable() {
            override fun run() {
                try {
                    if (invalidated) {
                        plugin.debug("$prefix Save async ignored (invalidated)")
                        return
                    }
                    adapter.save(file)
                } catch (ex: Exception) {
                    plugin.logger.severe("$prefix Error in saveAsync: ${ex.message}")
                    ex.printStackTrace()
                }
            }
        }.runTaskAsynchronously(plugin)

        return this
    }

    fun get(): T = adapter.get()

    // ================= DEFAULT SYSTEM =================

    fun saveDefault(): FileObject<T> {
        if (invalidated) {
            plugin.debug("$prefix Save default skipped (invalidated)")
            return this
        }

        if (!file.exists()) {
            try {
                plugin.debug("$prefix Saving default")
                file.parentFile?.mkdirs()
                if (plugin.getResource(name) != null) {
                    plugin.saveResource(name, false)
                } else {
                    file.createNewFile()
                }
            } catch (ex: Exception) {
                plugin.logger.severe("$prefix Error saving default: ${ex.message}")
                ex.printStackTrace()
            }
        }
        return this
    }

    fun copyDefaults(force: Boolean): FileObject<T> {
        if (invalidated) {
            plugin.debug("$prefix Copy defaults skipped (invalidated)")
            return this
        }

        try {
            if (adapter.get() is YamlConfiguration) {
                plugin.debug("$prefix Copy defaults (force=$force)")
                yaml().options().copyDefaults(force)
            }
        } catch (ex: Exception) {
            plugin.logger.severe("$prefix Error copying defaults: ${ex.message}")
            ex.printStackTrace()
        }
        return this
    }

    fun ensureDefaults(force: Boolean = false): FileObject<T> {
        if (invalidated) {
            plugin.debug("$prefix Ensure defaults skipped (invalidated)")
            return this
        }

        plugin.debug("$prefix Ensure defaults (force=$force)")
        saveDefault()
        reload()
        copyDefaults(force)
        return this
    }

    // ================= YAML =================

    fun yaml(): YamlConfiguration {
        return adapter.get() as? YamlConfiguration
            ?: error("File is not YAML ($name)")
    }

    fun getFloat(path: String): Float {
        return (yaml().get(path) as? Number)?.toFloat() ?: 0f
    }

    fun getAny(path: String): Any? {
        return yaml().get(path)
    }

    // ================= JSON =================

    fun json(): JsonObject {
        return adapter.get() as? JsonObject
            ?: error("File is not JSON ($name)")
    }

    fun getString(path: String): String {
        return when (val data = adapter.get()) {
            is YamlConfiguration -> data.getString(path) ?: ""
            is JsonObject -> data.get(path)?.asString ?: ""
            else -> error("Unsupported file type ($name)")
        }
    }

    fun getInt(path: String): Int {
        return when (val data = adapter.get()) {
            is YamlConfiguration -> data.getInt(path)
            is JsonObject -> data.get(path)?.asInt ?: 0
            else -> error("Unsupported file type ($name)")
        }
    }

    fun getBoolean(path: String): Boolean {
        return when (val data = adapter.get()) {
            is YamlConfiguration -> data.getBoolean(path)
            is JsonObject -> data.get(path)?.asBoolean ?: false
            else -> error("Unsupported file type ($name)")
        }
    }

    fun getElement(path: String): JsonElement? {
        return json().get(path)
    }

    // ================= COMMON SET =================

    fun set(path: String, value: Any?): FileObject<T> {
        if (invalidated) {
            plugin.debug("$prefix Set skipped for $path (invalidated)")
            return this
        }

        try {
            plugin.debug("$prefix Set $path = $value")

            when (adapter.get()) {
                is YamlConfiguration -> yaml().set(path, value)
                is JsonObject -> {
                    val json = json()
                    when (value) {
                        is Number -> json.addProperty(path, value)
                        is Boolean -> json.addProperty(path, value)
                        else -> json.addProperty(path, value?.toString())
                    }
                }
            }
        } catch (ex: Exception) {
            plugin.logger.severe("$prefix Error setting $path: ${ex.message}")
            ex.printStackTrace()
        }

        return this
    }

    fun invalidate() {
        invalidated = true
    }
}
