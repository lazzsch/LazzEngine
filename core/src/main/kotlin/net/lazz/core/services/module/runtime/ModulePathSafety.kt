package net.lazz.core.services.module.runtime

import java.io.File

/**
 * Path safety for jar resource extraction. Rejects absolute paths, backslash tricks,
 * NUL bytes and `..` segments before a file is created.
 */
object ModulePathSafety {

    fun resolve(root: File, entryName: String): File? {
        if (entryName.isBlank() || entryName.contains('\u0000')) return null
        if (entryName.startsWith("/") || entryName.startsWith("\\")) return null
        if (entryName.contains('\\')) return null
        if (entryName.split('/').any { it == ".." || it.isEmpty() }) return null

        val canonicalRoot = root.canonicalFile
        val target = File(canonicalRoot, entryName).canonicalFile
        val rootPath = canonicalRoot.path + File.separator

        return if (target.path.startsWith(rootPath)) target else null
    }
}
