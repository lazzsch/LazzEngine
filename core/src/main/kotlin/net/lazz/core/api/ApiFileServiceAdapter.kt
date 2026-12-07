package net.lazz.core.api

import com.google.gson.JsonObject
import net.lazz.api.service.FileObjectApi
import net.lazz.api.service.FileServiceApi
import net.lazz.core.services.file.FileObject
import net.lazz.core.services.file.FileService
import org.bukkit.configuration.file.YamlConfiguration

class ApiFileServiceAdapter(
    private val core: FileService
) : FileServiceApi {

    override fun getYaml(path: String): FileObjectApi = ApiFileObjectAdapter(core.getYaml(path))

    override fun getJson(path: String): FileObjectApi = ApiFileObjectAdapter(core.getJson(path))

    override fun unloadFolderSafe(path: String) = core.unloadFolderSafe(path)

    override fun unloadFolderNoSave(path: String) = core.unloadFolderNoSave(path)
}

private class ApiFileObjectAdapter(
    private val core: FileObject<*>
) : FileObjectApi {

    override fun get(): Any = core.get() as Any

    override fun reload(): FileObjectApi {
        core.reload()
        return this
    }

    override fun save(): FileObjectApi {
        core.save()
        return this
    }

    override fun ensureDefaults(force: Boolean): FileObjectApi {
        core.ensureDefaults(force)
        return this
    }

    override fun yaml(): YamlConfiguration = core.yaml()

    override fun json(): JsonObject = core.json()

    override fun getString(path: String): String = core.getString(path)

    override fun getInt(path: String): Int = core.getInt(path)

    override fun getBoolean(path: String): Boolean = core.getBoolean(path)

    override fun set(path: String, value: Any?): FileObjectApi {
        core.set(path, value)
        return this
    }

    override fun invalidate() {
        core.invalidate()
    }
}
