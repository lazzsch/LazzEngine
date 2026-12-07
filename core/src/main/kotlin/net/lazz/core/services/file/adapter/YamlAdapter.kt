package net.lazz.core.services.file.adapter

import net.lazz.core.Core
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.io.StringReader

class YamlAdapter(
    private val name: String,
    private val plugin: Core
) : FileAdapter<YamlConfiguration> {

    private var config: YamlConfiguration = YamlConfiguration()
    private val timeScalarPattern = Regex("""^(?:[01]\d|2[0-3]):[0-5]\d$""")

    override fun load(file: File) {
        if (!file.exists()) {
            file.parentFile?.mkdirs()

            if (plugin.getResource(name) != null) {
                plugin.saveResource(name, false)
            } else {
                file.createNewFile()
            }
        }

        config = loadYaml(file.readText())

        plugin.getResource(name)?.let {
            val def = it.reader().use { reader ->
                loadYaml(reader.readText())
            }
            config.setDefaults(def)
        }
    }

    override fun save(file: File) {
        file.parentFile?.mkdirs()

        val yaml = config.saveToString()
        file.writeText(requoteYamlStrings(yaml))
    }

    override fun get(): YamlConfiguration = config

    private fun loadYaml(text: String): YamlConfiguration {
        return YamlConfiguration.loadConfiguration(StringReader(normalizeTimeScalars(text)))
    }

    private fun normalizeTimeScalars(text: String): String {
        if (text.isEmpty()) return text

        val lineSeparator = if (text.contains("\r\n")) "\r\n" else "\n"
        val lines = text.replace("\r\n", "\n").split("\n").toMutableList()

        for (index in lines.indices) {
            lines[index] = normalizeTimeScalarLine(lines[index])
        }

        return lines.joinToString(lineSeparator)
    }

    private fun normalizeTimeScalarLine(line: String): String {
        val match = mapValueLine.matchEntire(line) ?: listValueLine.matchEntire(line) ?: return line
        val normalizedValue = normalizeTimeScalarValue(match.groupValues[2])

        return if (normalizedValue == match.groupValues[2]) {
            line
        } else {
            match.groupValues[1] + normalizedValue + match.groupValues[3]
        }
    }

    private fun normalizeTimeScalarValue(rawValue: String): String {
        val value = rawValue.trim()

        if (value.isEmpty()) {
            return rawValue
        }

        if (value.startsWith("!!") || value.startsWith("\"") || value.startsWith("'") || value.startsWith("|") || value.startsWith(">")) {
            return rawValue
        }

        val unwrapped = unwrapScalar(value)
        return if (timeScalarPattern.matches(unwrapped)) {
            "!!str $unwrapped"
        } else {
            rawValue
        }
    }

    private fun requoteYamlStrings(yaml: String): String {
        if (yaml.isEmpty()) return yaml

        val lineSeparator = if (yaml.contains("\r\n")) "\r\n" else "\n"
        val lines = yaml.replace("\r\n", "\n").split("\n").toMutableList()
        val indentUnit = " ".repeat(config.options().indent().coerceAtLeast(1))

        rewriteSection(lines, config, 0, "", indentUnit)

        return lines.joinToString(lineSeparator)
    }

    private fun rewriteSection(
        lines: MutableList<String>,
        section: ConfigurationSection,
        startIndex: Int,
        indent: String,
        indentUnit: String
    ): Int {
        var index = startIndex

        for ((key, value) in section.getValues(false)) {
            index = findLine(lines, index, indent, "$key:")
            if (index < 0 || index >= lines.size) {
                return lines.size
            }

            when (value) {
                is ConfigurationSection -> {
                    index = rewriteSection(lines, value, index + 1, indent + indentUnit, indentUnit)
                }

                is List<*> -> {
                    index = rewriteList(lines, value, index + 1, indent, indentUnit)
                }

                is String -> {
                    if (value.contains('\n')) {
                        index = skipBlockValue(lines, index + 1, indent.length)
                    } else {
                        lines[index] = quotePlainScalarLine(lines[index])
                        index++
                    }
                }

                else -> {
                    index++
                }
            }
        }

        return index
    }

    private fun rewriteList(
        lines: MutableList<String>,
        list: List<*>,
        startIndex: Int,
        itemIndent: String,
        indentUnit: String
    ): Int {
        var index = startIndex
        val valueIndent = itemIndent + indentUnit

        for (value in list) {
            index = findLine(lines, index, itemIndent, "- ")
            if (index < 0 || index >= lines.size) {
                return lines.size
            }

            if (!lines[index].startsWith(valueIndent)) {
                lines[index] = valueIndent + lines[index].trimStart()
            }

            when (value) {
                is ConfigurationSection -> {
                    index = rewriteSection(lines, value, index + 1, valueIndent + indentUnit, indentUnit)
                }

                is List<*> -> {
                    index = rewriteList(lines, value, index + 1, valueIndent, indentUnit)
                }

                is String -> {
                    if (value.contains('\n')) {
                        index = skipBlockValue(lines, index + 1, valueIndent.length)
                    } else {
                        lines[index] = quotePlainScalarLine(lines[index])
                        index++
                    }
                }

                else -> {
                    index++
                }
            }
        }

        return index
    }

    private fun findLine(
        lines: List<String>,
        startIndex: Int,
        indent: String,
        prefix: String
    ): Int {
        for (i in startIndex until lines.size) {
            if (lines[i].startsWith("$indent$prefix")) {
                return i
            }
        }

        return -1
    }

    private fun skipBlockValue(lines: List<String>, startIndex: Int, parentIndent: Int): Int {
        var index = startIndex

        while (index < lines.size) {
            val line = lines[index]
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                index++
                continue
            }

            val lineIndent = line.takeWhile { it == ' ' }.length
            if (lineIndent <= parentIndent) {
                break
            }

            index++
        }

        return index
    }

    private fun quotePlainScalarLine(line: String): String {
        val mapMatch = mapValueLine.matchEntire(line)
        if (mapMatch != null) {
            return mapMatch.groupValues[1] +
                renderScalarValue(mapMatch.groupValues[2]) +
                mapMatch.groupValues[3]
        }

        val listMatch = listValueLine.matchEntire(line)
        if (listMatch != null) {
            return listMatch.groupValues[1] +
                renderScalarValue(listMatch.groupValues[2]) +
                listMatch.groupValues[3]
        }

        return line
    }

    private fun renderScalarValue(rawValue: String): String {
        val value = rawValue.trim()

        if (value.isEmpty()) {
            return rawValue
        }

        if (value.startsWith("!!")) {
            return rawValue
        }

        val unwrapped = unwrapScalar(value)

        if (timeScalarPattern.matches(unwrapped)) {
            return unwrapped
        }

        if (value.startsWith("\"") || value.startsWith("'") || value.startsWith("|") || value.startsWith(">")) {
            return rawValue
        }

        return "\"" + escapeYaml(rawValue) + "\""
    }

    private fun unwrapScalar(value: String): String {
        if (value.length < 2) {
            return value
        }

        val startsAndEndsWithDoubleQuotes = value.startsWith("\"") && value.endsWith("\"")
        val startsAndEndsWithSingleQuotes = value.startsWith("'") && value.endsWith("'")

        return if (startsAndEndsWithDoubleQuotes || startsAndEndsWithSingleQuotes) {
            value.substring(1, value.length - 1)
        } else {
            value
        }
    }

    private fun escapeYaml(value: String): String {
        val builder = StringBuilder(value.length + 8)

        value.forEach { ch ->
            when (ch) {
                '\\' -> builder.append("\\\\")
                '"' -> builder.append("\\\"")
                '\n' -> builder.append("\\n")
                '\r' -> builder.append("\\r")
                '\t' -> builder.append("\\t")
                '\b' -> builder.append("\\b")
                '\u0000' -> builder.append("\\0")
                else -> builder.append(ch)
            }
        }

        return builder.toString()
    }

    private companion object {
        val mapValueLine = Regex("""^(\s*[^:#\n]+:\s+)(.*?)(\s*(?:#.*)?)$""")
        val listValueLine = Regex("""^(\s*-\s+)(.*?)(\s*(?:#.*)?)$""")
    }
}
