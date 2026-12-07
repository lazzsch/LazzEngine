package net.lazz.core.services.module.runtime

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import javax.tools.ToolProvider

data class BuiltJar(
    val jar: File,
    val classesDir: File
)

/**
 * Compiles real Java sources with the JDK compiler and packages selected classes.
 * This lets the class-loader tests exercise genuine class identity, not mocks.
 */
object JavaJarBuilder {

    fun build(
        root: File,
        jarName: String,
        sources: Map<String, String>,
        classpath: List<File> = emptyList(),
        includePrefixes: List<String> = emptyList()
    ): BuiltJar {
        val sourceDir = File(root, "src-${jarName.removeSuffix(".jar")}")
        val classesDir = File(root, "classes-${jarName.removeSuffix(".jar")}")
        sourceDir.mkdirs()
        classesDir.mkdirs()

        val sourceFiles = sources.map { (path, content) ->
            val file = File(sourceDir, path)
            file.parentFile.mkdirs()
            file.writeText(content)
            file
        }

        val compiler = ToolProvider.getSystemJavaCompiler()
            ?: error("Tests require a JDK (javax.tools.JavaCompiler is not available)")

        val args = mutableListOf(
            "-d", classesDir.absolutePath,
            "-classpath", (classpath + listOf(classesDir)).joinToString(File.pathSeparator) { it.absolutePath }
        )
        args += sourceFiles.map { it.absolutePath }

        val exit = compiler.run(null, null, null, *args.toTypedArray())
        check(exit == 0) { "Java compilation failed for $jarName" }

        val jar = File(root, jarName)
        val allClasses = classesDir.walkTopDown()
            .filter { it.isFile && it.extension == "class" }
            .toList()

        val selected = if (includePrefixes.isEmpty()) {
            allClasses
        } else {
            allClasses.filter { file ->
                val relative = file.relativeTo(classesDir).invariantSeparatorsPath
                includePrefixes.any { prefix ->
                    val normalized = prefix.replace('.', '/')
                    relative.startsWith("$normalized/")
                }
            }
        }

        JarOutputStream(FileOutputStream(jar)).use { output ->
            selected.forEach { file ->
                val entryName = file.relativeTo(classesDir).invariantSeparatorsPath
                output.putNextEntry(JarEntry(entryName))
                Files.copy(file.toPath(), output)
                output.closeEntry()
            }
        }

        return BuiltJar(jar, classesDir)
    }
}
