package net.lazz.core.services.database.driver.file

import net.lazz.core.Core
import net.lazz.core.services.database.driver.DatabaseDriver
import net.lazz.core.services.user.repository.adapter.file.FileCollectionAdapter
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class FileDriver(
    private val plugin: Core,
    private val path: String
) : DatabaseDriver {

    private val collections = ConcurrentHashMap<String, FileDatabaseEngine>()
    private lateinit var root: File

    override fun connect() {

        val file = File(path)

        root = if (file.isAbsolute) {
            file
        } else {
            File(plugin.dataFolder, path)
        }

        if (!root.exists()) {
            root.mkdirs()
        }
    }

    override fun disconnect() {
        collections.values.forEach { it.flush() }
    }

    override fun isConnected(): Boolean = this::root.isInitialized

    override fun getCollection(name: String): Any {
        val engine = collections.computeIfAbsent(name) {
            FileDatabaseEngine(File(root, name))
        }
        return FileCollectionAdapter(engine)
    }
}