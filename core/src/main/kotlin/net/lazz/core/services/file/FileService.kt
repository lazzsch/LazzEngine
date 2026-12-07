package net.lazz.core.services.file

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import net.lazz.core.Core
import net.lazz.core.CoreState
import net.lazz.core.annotation.OnDisable
import net.lazz.core.annotation.OnEnable
import net.lazz.core.annotation.OnLoad
import net.lazz.core.annotation.Service
import net.lazz.core.services.file.adapter.FileAdapter
import net.lazz.core.services.file.adapter.JsonAdapter
import net.lazz.core.services.file.adapter.YamlAdapter
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.scheduler.BukkitRunnable
import java.io.File
import java.util.concurrent.ConcurrentHashMap

@Service
class FileService(
    private val plugin: Core
) {

    private val cache = ConcurrentHashMap<String, FileObject<*>>()
    private val gson: Gson = GsonBuilder()
        .setPrettyPrinting()
        .disableHtmlEscaping()
        .create()
    private val prefix = "[FileService]"

    // ================= LIFECYCLE =================

    @OnLoad
    fun onLoad() {
        plugin.logger.info("$prefix Loading...")
    }

    @OnEnable
    fun onEnable() {
        plugin.logger.info("$prefix Enabled.")
    }

    @OnDisable
    fun onDisable() {
        plugin.logger.info("$prefix Saving all files before shutdown...")
        saveAll()
        plugin.logger.info("$prefix Disabled.")
    }

    // ================= API =================

    fun getYaml(path: String): FileObject<YamlConfiguration> {
        return get(normalize(path), FileType.YAML)
    }

    fun getJson(path: String): FileObject<JsonObject> {
        return get(normalize(path), FileType.JSON)
    }

    fun of(folder: String): FileScope {
        return FileScope(this, normalize(folder))
    }

    // ================= CORE =================

    @Suppress("UNCHECKED_CAST")
    private fun <T> get(path: String, type: FileType): FileObject<T> {
        val key = "$path:$type"

        return cache.computeIfAbsent(key) {

            plugin.debug("$prefix Creating FileObject: $key")

            val file = File(plugin.dataFolder, path)
            file.parentFile?.mkdirs()

            val adapter: FileAdapter<*> = createAdapter(path, type)

            FileObject(path, adapter, file, plugin)

        } as FileObject<T>
    }

    private fun createAdapter(name: String, type: FileType): FileAdapter<*> {
        return when (type) {
            FileType.YAML -> YamlAdapter(name, plugin)
            FileType.JSON -> JsonAdapter(name, plugin, gson)
        }
    }

    private fun normalize(path: String): String {
        return path.replace("\\", "/")
    }

    // ================= INIT GLOBAL =================

    fun init(vararg files: String) {
        files.forEach {
            getFile(it).ensureDefaults()
        }
    }

    // ================= ASYNC =================

    fun reloadAllAsync(after: (() -> Unit)? = null) {
        val total = cache.size

        if (total == 0) {
            after?.invoke()
            return
        }

        var completed = 0

        cache.values.forEach { file ->
            object : BukkitRunnable() {
                override fun run() {
                    file.reload()

                    completed++
                    if (completed >= total) {
                        object : BukkitRunnable() {
                            override fun run() {
                                after?.invoke()
                            }
                        }.runTask(plugin)
                    }
                }
            }.runTaskAsynchronously(plugin)
        }
    }

    fun saveAllAsync() {
        cache.values.forEach {
            it.saveAsync()
        }
    }

    // ================= UTILS =================

    fun unloadFolderSafe(folder: String, after: (() -> Unit)? = null) {
        val normalized = normalize(folder)
        val dir = File(plugin.dataFolder, normalized)

        if (!dir.exists() || !dir.isDirectory) {
            unloadFolderNoSave(normalized, after)
            return
        }

        if (plugin.state == CoreState.STOPPING) {
            unloadFolderSync(normalized)
            after?.invoke()
            return
        }

        unloadFolderAsync(normalized, after)
    }

    fun unloadFolderNoSave(folder: String, after: (() -> Unit)? = null) {
        val normalized = normalize(folder)
        val entries = cache.entries.filter { it.key.startsWith(normalized) }

        if (entries.isEmpty()) {
            after?.invoke()
            return
        }

        entries.forEach { (key, _) ->
            cache[key]?.invalidate()
            cache.remove(key)
        }

        after?.invoke()
    }

    private fun unloadFolderAsync(folder: String, after: (() -> Unit)? = null) {

        val normalized = normalize(folder)
        val dir = File(plugin.dataFolder, normalized)

        if (!dir.exists() || !dir.isDirectory) {
            after?.invoke()
            return
        }

        val entries = cache.entries.filter { it.key.startsWith(normalized) }

        if (entries.isEmpty()) {
            after?.invoke()
            return
        }

        var completed = 0
        val total = entries.size

        entries.forEach { (key, file) ->

            object : BukkitRunnable() {

                override fun run() {

                    try {
                        file.save()
                    } catch (ex: Exception) {
                        plugin.logger.severe("$prefix Error saving $key: ${ex.message}")
                    }

                    file.invalidate()
                    cache.remove(key)

                    val done = synchronized(this@FileService) {
                        completed++
                        completed >= total
                    }

                    if (done) {
                        after?.let {
                            object : BukkitRunnable() {
                                override fun run() {
                                    it.invoke()
                                }
                            }.runTask(plugin)
                        }
                    }
                }

            }.runTaskAsynchronously(plugin)
        }
    }

    private fun unloadFolderSync(folder: String) {
        val normalized = normalize(folder)
        val entries = cache.entries.filter { it.key.startsWith(normalized) }

        entries.forEach { (key, file) ->
            try {
                file.save()
            } catch (ex: Exception) {
                plugin.logger.severe("$prefix Error saving $key: ${ex.message}")
            }

            file.invalidate()
            cache.remove(key)
        }
    }

    fun saveAll() {
        cache.values.forEach { it.save() }
    }

    fun reloadAll() {
        cache.values.forEach { it.reload() }
    }

    fun exists(path: String): Boolean {
        return File(plugin.dataFolder, normalize(path)).exists()
    }

    fun delete(path: String): Boolean {
        val file = File(plugin.dataFolder, normalize(path))
        return file.exists() && file.delete()
    }

    fun getFilesInDirectory(directory: String): List<String> {
        val folder = File(plugin.dataFolder, normalize(directory))

        if (!folder.exists()) return emptyList()

        return folder.walkTopDown()
            .filter { it.isFile }
            .map { it.relativeTo(plugin.dataFolder).path.replace("\\", "/") }
            .toList()
    }

    @Suppress("UNCHECKED_CAST")
    internal fun getFile(path: String): FileObject<*> {
        val normalized = normalize(path)

        return when {
            normalized.endsWith(".yml") || normalized.endsWith(".yaml") ->
                get<YamlConfiguration>(normalized, FileType.YAML)

            normalized.endsWith(".json") ->
                get<JsonObject>(normalized, FileType.JSON)

            else -> error("Unsupported file type: $path")
        }
    }
}
