package net.lazz.core.services.file

import com.google.gson.JsonObject
import org.bukkit.configuration.file.YamlConfiguration

class FileScope(
    private val service: FileService,
    private val folder: String
) {

    fun init(vararg files: String): FileScope {
        files.forEach { name ->
            service.getFile("$folder/$name")
                .ensureDefaults()
        }
        return this
    }

    fun getYaml(name: String): FileObject<YamlConfiguration> {
        return service.getYaml("$folder/$name")
    }

    fun getJson(name: String): FileObject<JsonObject> {
        return service.getJson("$folder/$name")
    }

    fun exists(name: String): Boolean {
        return service.exists("$folder/$name")
    }

    fun delete(name: String): Boolean {
        return service.delete("$folder/$name")
    }

    fun list(): List<String> {
        return service.getFilesInDirectory(folder)
    }
}