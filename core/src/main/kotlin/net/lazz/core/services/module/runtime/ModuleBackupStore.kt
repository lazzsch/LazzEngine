package net.lazz.core.services.module.runtime

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties
import java.util.jar.JarFile

data class ModuleBackup(val moduleId: String, val version: String, val file: File, val createdAt: Long)

/** Crash-safe, integrity-checked module jar backups. */
class ModuleBackupStore(private val root: File, private val keepPerModule: Int = 5) {
    init { require(keepPerModule > 0); if (!root.exists() && !root.mkdirs()) error("Cannot create backup directory $root") }

    fun backup(moduleId: String, version: String, jar: File): ModuleBackup {
        require(jar.isFile) { "Cannot back up missing jar: ${jar.absolutePath}" }
        val normalized = moduleKey(moduleId)
        validateJar(jar)
        val directory = File(root, normalized)
        if (!directory.exists() && !directory.mkdirs()) error("Cannot create backup directory $directory")
        val timestamp = System.currentTimeMillis()
        val safeVersion = version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val stem = "${safeVersion}_${timestamp}_${java.util.UUID.randomUUID()}"
        val target = File(directory, "$stem.jar")
        val metadata = File(directory, "$stem.properties")
        val tempJar = File(directory, ".$stem.jar.tmp")
        val tempMetadata = File(directory, ".$stem.properties.tmp")
        try {
            Files.copy(jar.toPath(), tempJar.toPath())
            validateJar(tempJar)
            val hash = sha256(tempJar)
            Properties().apply {
                setProperty("module", normalized)
                setProperty("version", version)
                setProperty("createdAt", timestamp.toString())
                setProperty("source", jar.name)
                setProperty("sha256", hash)
            }.also { props -> tempMetadata.outputStream().use { props.store(it, "LazzEngine module backup") } }
            publish(tempJar, target)
            try { publish(tempMetadata, metadata) } catch (failure: Throwable) {
                Files.deleteIfExists(target.toPath())
                throw failure
            }
            prune(normalized)
            return ModuleBackup(normalized, version, target, timestamp)
        } finally {
            Files.deleteIfExists(tempJar.toPath())
            Files.deleteIfExists(tempMetadata.toPath())
        }
    }

    fun latest(moduleId: String): ModuleBackup? = list(moduleId).maxByOrNull { it.createdAt }

    fun list(moduleId: String): List<ModuleBackup> {
        val directory = File(root, moduleKey(moduleId))
        if (!directory.isDirectory) return emptyList()
        return directory.listFiles { file -> file.isFile && file.name.endsWith(".jar") && !file.name.endsWith(".tmp.jar") }
            ?.mapNotNull { jar -> readValidBackup(moduleId, jar) }
            ?.sortedByDescending { it.createdAt }
            .orEmpty()
    }

    fun restore(backup: ModuleBackup, target: File) {
        val verified = readValidBackup(backup.moduleId, backup.file)
            ?: throw IllegalArgumentException("Backup failed structure or SHA-256 validation: ${backup.file}")
        require(verified.version == backup.version && verified.createdAt == backup.createdAt) { "Backup metadata changed since listing" }
        val targetDirectory = target.absoluteFile.parentFile.toPath()
        Files.createDirectories(targetDirectory)
        val temp = Files.createTempFile(targetDirectory, ".${target.name}.", ".restore.tmp").toFile()
        try {
            Files.copy(backup.file.toPath(), temp.toPath(), StandardCopyOption.REPLACE_EXISTING)
            validateJar(temp)
            require(sha256(temp) == metadataFor(backup.file).getProperty("sha256")) { "Backup SHA-256 mismatch" }
            // Do not fall back to copying over the active jar: an interrupted copy
            // could truncate the only runnable generation. ModuleFileOps fails closed
            // when the filesystem cannot atomically replace it.
            ModuleFileOps.replace(temp, target)
        } finally { Files.deleteIfExists(temp.toPath()) }
    }

    fun prune(moduleId: String) {
        list(moduleId).drop(keepPerModule).forEach { backup ->
            Files.deleteIfExists(backup.file.toPath())
            Files.deleteIfExists(metadataFile(backup.file).toPath())
        }
    }

    private fun readValidBackup(moduleId: String, jar: File): ModuleBackup? = runCatching {
        val props = metadataFor(jar)
        require(props.getProperty("module") == moduleKey(moduleId))
        require(props.getProperty("sha256") == sha256(jar))
        validateJar(jar)
        ModuleBackup(moduleKey(moduleId), props.getProperty("version"), jar, props.getProperty("createdAt").toLong())
    }.getOrNull()

    private fun metadataFor(jar: File): Properties = Properties().apply {
        metadataFile(jar).inputStream().use { load(it) }
    }
    private fun metadataFile(jar: File) = File(jar.parentFile, jar.name.removeSuffix(".jar") + ".properties")

    private fun moduleKey(id: String): String {
        val normalized = id.lowercase()
        require(normalized.matches(Regex("[a-z0-9][a-z0-9._-]{0,127}")) && normalized != "." && normalized != "..") {
            "Invalid module id for backup storage"
        }
        return normalized
    }

    private fun validateJar(file: File) {
        JarFile(file, true).use { jar ->
            val entries = jar.entries().asSequence().filterNot { it.isDirectory }.toList()
            require(entries.isNotEmpty()) { "Jar is empty: ${file.name}" }
            entries.forEach { entry -> jar.getInputStream(entry).use { input -> input.transferTo(java.io.OutputStream.nullOutputStream()) } }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun publish(temp: File, target: File) {
        try { Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE) }
        catch (_: AtomicMoveNotSupportedException) { Files.move(temp.toPath(), target.toPath()) }
    }
}
