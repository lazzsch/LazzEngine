package net.lazz.core.services.module.runtime

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Replaces a module jar without exposing a partially written artifact. The staging file
 * is copied in the target directory and atomically moved. If atomic replacement is not
 * supported, replacement fails closed and the current target is left untouched.
 */
object ModuleFileOps {

    /** Probes atomic replacement in the target directory before a live generation is unloaded. */
    fun requireAtomicReplaceSupport(
        target: File,
        atomicReplace: (Path, Path) -> Unit = { from, to ->
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            Unit
        }
    ) {
        val directory = target.absoluteFile.parentFile.toPath()
        Files.createDirectories(directory)
        val source = Files.createTempFile(directory, ".lazz-atomic-probe-source-", ".tmp")
        val destination = Files.createTempFile(directory, ".lazz-atomic-probe-target-", ".tmp")
        try {
            Files.writeString(source, "source")
            Files.writeString(destination, "target")
            atomicReplace(source, destination)
            check(Files.readString(destination) == "source" && !Files.exists(source)) {
                "Filesystem atomic replacement probe did not replace the target"
            }
        } finally {
            Files.deleteIfExists(source)
            Files.deleteIfExists(destination)
        }
    }

    fun replace(
        source: File,
        target: File,
        atomicReplace: (Path, Path) -> Unit = { from, to ->
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            Unit
        }
    ) {
        require(source.exists()) { "Source file does not exist: ${source.absolutePath}" }
        target.parentFile?.mkdirs()

        val temp = File(
            target.parentFile ?: File("."),
            ".${target.name}.tmp-${System.nanoTime()}"
        )

        try {
            Files.copy(source.toPath(), temp.toPath(), StandardCopyOption.REPLACE_EXISTING)

            atomicReplace(temp.toPath(), target.toPath())
        } finally {
            runCatching { Files.deleteIfExists(temp.toPath()) }
        }
    }
}
