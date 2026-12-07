package net.lazz.modules.voxypoints.service

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import net.lazz.core.Core
import net.lazz.core.services.file.FileObject
import net.lazz.core.services.file.FileService
import net.lazz.core.services.language.LanguageService
import org.bukkit.Bukkit
import java.util.Locale

class VoxyPointsSettingsService(
    private val plugin: Core,
    private val languageService: LanguageService,
    private val fileService: FileService
) {

    private val moduleId = "voxypoints"
    private val logPrefix = "VoxyPoints"
    private val defaultStartBalance = 1000
    private val defaultNpcName = "&6VoxyPoints NPC"
    private val defaultNpcSpawnDistance = 20.0
    private val defaultNpcDespawnDistance = 20.0
    private val defaultNpcHologramOffset = 2.2
    private val maxNpcHologramLines = 14
    private val messagesFolder = "modules/$moduleId/messages"
    private val hologramLinesPath = "voxypoints.hologram.lines"

    val config = fileService.getYaml("modules/voxypoints/config.yml").ensureDefaults()

    init {
        normalizeDefaults(save = true)
    }

    fun reloadConfig() {
        config.reload()
        normalizeDefaults(save = true)
    }

    fun reloadConfigAsync(after: (() -> Unit)? = null) {
        config.reloadAsync {
            normalizeDefaults(save = true)
            after?.invoke()
        }
    }

    fun reloadLanguages() {
        languageService.reloadModule(moduleId)
        normalizeDefaults(save = true)
    }

    fun reloadLanguagesAsync(after: (() -> Unit)? = null) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable {
            try {
                languageService.reloadModule(moduleId)
                normalizeDefaults(save = true)
            } finally {
                if (after != null) {
                    Bukkit.getScheduler().runTask(plugin, Runnable { after.invoke() })
                }
            }
        })
    }

    fun isDebugEnabled(): Boolean {
        return config.get().getBoolean("debug", false)
    }

    fun isVerboseEnabled(): Boolean {
        return config.get().getBoolean("verbose", true)
    }

    fun getStartBalance(): Int {
        return config.get().getInt("start-balance", defaultStartBalance).coerceAtLeast(0)
    }

    fun setStartBalance(value: Int): Int {
        val balance = value.coerceAtLeast(0)
        config.set("start-balance", balance).save()
        return balance
    }

    fun isShopEnabled(): Boolean {
        return config.get().getBoolean("shop.enabled", true)
    }

    fun isNpcHologramEnabled(): Boolean {
        return config.get().getBoolean("shop.npc.hologram", false)
    }

    fun getNpcName(): String {
        return config.get().getString("shop.npc.name")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: defaultNpcName
    }

    fun setNpcName(value: String): String {
        val normalized = value.trim()
        val name = if (
            normalized.isEmpty() ||
            normalized == "-" ||
            normalized.equals("clear", ignoreCase = true)
        ) {
            defaultNpcName
        } else {
            normalized
        }
        config.set("shop.npc.name", name).save()
        return name
    }

    fun getNpcSpawnDistance(): Double {
        return config.get().getDouble("shop.npc.visibility.spawn-distance", defaultNpcSpawnDistance)
            .coerceAtLeast(0.0)
    }

    fun getNpcDespawnDistance(): Double {
        return config.get().getDouble("shop.npc.visibility.despawn-distance", defaultNpcDespawnDistance)
            .coerceAtLeast(getNpcSpawnDistance())
    }

    fun setNpcSpawnDistance(value: Double): Double {
        val spawnDistance = value.coerceAtLeast(0.0)
        val yaml = config.get()
        val currentDespawn = yaml.getDouble("shop.npc.visibility.despawn-distance", defaultNpcDespawnDistance)

        yaml.set("shop.npc.visibility.spawn-distance", spawnDistance)
        if (currentDespawn < spawnDistance) {
            yaml.set("shop.npc.visibility.despawn-distance", spawnDistance)
        }

        config.save()
        return spawnDistance
    }

    fun setNpcDespawnDistance(value: Double): Double {
        val despawnDistance = value.coerceAtLeast(getNpcSpawnDistance())
        config.set("shop.npc.visibility.despawn-distance", despawnDistance).save()
        return despawnDistance
    }

    fun getNpcHologramOffset(): Double {
        return config.get().getDouble("shop.npc.hologram-offset", defaultNpcHologramOffset)
    }

    fun getDefaultLanguage(): String {
        return languageService.defaultLanguage.lowercase(Locale.ROOT)
    }

    fun getNpcHologramLanguages(): List<String> {
        return buildList {
            add(getDefaultLanguage())
            addAll(languageService.getAvailableLanguages(moduleId))
        }
            .map { normalizeLanguageCode(it) }
            .filter { it.isNotBlank() }
            .distinct()
    }

    fun getNpcHologramLines(language: String): List<Any?> {
        return readHologramLines(normalizeLanguageCode(language))
    }

    fun getNpcHologramLines(): List<Any?> {
        return getNpcHologramLines(getDefaultLanguage())
    }

    fun getNpcHologramLineCount(language: String): Int {
        return getNpcHologramLines(language).size
    }

    fun getNpcHologramLineCount(): Int {
        return getNpcHologramLineCount(getDefaultLanguage())
    }

    fun getNpcHologramMaxLineCount(): Int {
        return maxNpcHologramLines
    }

    fun getNpcHologramRemainingLineCount(language: String): Int {
        return (maxNpcHologramLines - getNpcHologramLineCount(language)).coerceAtLeast(0)
    }

    fun getNpcHologramRemainingLineCount(): Int {
        return getNpcHologramRemainingLineCount(getDefaultLanguage())
    }

    fun getNpcHologramLinesByLanguage(): Map<String, List<Any?>> {
        return getNpcHologramLanguages().associateWith { getNpcHologramLines(it) }
    }

    private fun languageFile(language: String): FileObject<JsonObject> {
        return fileService.getJson("$messagesFolder/${normalizeLanguageCode(language)}.json")
    }

    private fun readHologramLines(language: String): List<Any?> {
        val element = resolveJsonElement(languageFile(language).json(), hologramLinesPath)
        return jsonElementToList(element)
    }

    private fun hasHologramLinesPath(language: String): Boolean {
        return resolveJsonElement(languageFile(language).json(), hologramLinesPath) != null
    }

    private fun writeHologramLines(language: String, lines: List<Any?>): List<Any?> {
        val normalizedLanguage = normalizeLanguageCode(language)
        val normalizedLines = lines.mapNotNull { it }.take(maxNpcHologramLines)
        val file = languageFile(normalizedLanguage)
        val json = file.json()

        setJsonElement(
            json = json,
            path = hologramLinesPath,
            value = toJsonElement(normalizedLines)
        )

        file.save()
        return normalizedLines
    }

    private fun resolveJsonElement(json: JsonObject?, path: String): JsonElement? {
        if (json == null) return null

        var current: JsonElement = json

        for (part in path.split(".")) {
            if (!current.isJsonObject) return null
            current = current.asJsonObject.get(part) ?: return null
        }

        return current
    }

    private fun setJsonElement(json: JsonObject, path: String, value: JsonElement?) {
        val parts = path.split(".")
        if (parts.isEmpty()) return

        var current = json
        for (part in parts.dropLast(1)) {
            val next = current.get(part)
            val nextObject = if (next != null && next.isJsonObject) {
                next.asJsonObject
            } else {
                val created = JsonObject()
                current.add(part, created)
                created
            }
            current = nextObject
        }

        val leaf = parts.last()
        if (value == null || value is JsonNull) {
            current.remove(leaf)
        } else {
            current.add(leaf, value)
        }
    }

    private fun toJsonElement(value: Any?): JsonElement {
        return when (value) {
            null -> JsonNull.INSTANCE
            is JsonElement -> value
            is String -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            is Boolean -> JsonPrimitive(value)
            is Map<*, *> -> {
                val json = JsonObject()
                value.forEach { (key, child) ->
                    val jsonKey = key?.toString()?.takeIf { it.isNotBlank() } ?: return@forEach
                    json.add(jsonKey, toJsonElement(child))
                }
                json
            }
            is Iterable<*> -> {
                val json = JsonArray()
                value.forEach { json.add(toJsonElement(it)) }
                json
            }
            is Array<*> -> {
                val json = JsonArray()
                value.forEach { json.add(toJsonElement(it)) }
                json
            }
            else -> JsonPrimitive(value.toString())
        }
    }

    private fun jsonElementToList(element: JsonElement?): List<Any?> {
        return when (element) {
            null, JsonNull.INSTANCE -> emptyList()
            is JsonArray -> element.mapNotNull { jsonElementToValue(it) }
            else -> listOfNotNull(jsonElementToValue(element))
        }
    }

    private fun jsonElementToValue(element: JsonElement?): Any? {
        return when {
            element == null || element.isJsonNull -> null
            element.isJsonPrimitive -> {
                val primitive = element.asJsonPrimitive
                when {
                    primitive.isBoolean -> primitive.asBoolean
                    primitive.isNumber -> primitive.asNumber
                    else -> primitive.asString
                }
            }
            element.isJsonObject -> {
                element.asJsonObject.entrySet().associate { (key, value) ->
                    key to jsonElementToValue(value)
                }
            }
            element.isJsonArray -> {
                element.asJsonArray.mapNotNull { jsonElementToValue(it) }
            }
            else -> element.toString()
        }
    }

    fun toggleDebug(): Boolean {
        val enabled = !isDebugEnabled()
        config.set("debug", enabled).save()
        return enabled
    }

    fun toggleVerbose(): Boolean {
        val enabled = !isVerboseEnabled()
        config.set("verbose", enabled).save()
        return enabled
    }

    fun toggleShopEnabled(): Boolean {
        val enabled = !isShopEnabled()
        config.set("shop.enabled", enabled).save()
        return enabled
    }

    fun toggleNpcHologramEnabled(): Boolean {
        val enabled = !isNpcHologramEnabled()
        config.set("shop.npc.hologram", enabled).save()
        return enabled
    }

    fun setShopEnabled(value: Boolean): Boolean {
        config.set("shop.enabled", value).save()
        return value
    }

    fun setNpcHologramEnabled(value: Boolean): Boolean {
        config.set("shop.npc.hologram", value).save()
        return value
    }

    fun setNpcHologramOffset(value: Double): Double {
        val offset = value
        config.set("shop.npc.hologram-offset", offset).save()
        return offset
    }

    fun setNpcHologramLines(language: String, lines: List<Any?>): List<Any?> {
        return writeHologramLines(language, lines)
    }

    fun setNpcHologramLines(lines: List<Any?>): List<Any?> {
        return setNpcHologramLines(getDefaultLanguage(), lines)
    }

    fun addNpcHologramLine(language: String, line: Any?): Int {
        if (getNpcHologramLineCount(language) >= maxNpcHologramLines) {
            return -1
        }

        val lines = getNpcHologramLines(language).toMutableList()
        lines.add(line)
        setNpcHologramLines(language, lines)
        return lines.lastIndex
    }

    fun addNpcHologramLine(line: Any?): Int {
        return addNpcHologramLine(getDefaultLanguage(), line)
    }

    fun addNpcHologramLines(language: String, linesToAdd: List<Any?>): Int {
        val normalized = linesToAdd.mapNotNull { it }
        if (normalized.isEmpty()) {
            return -1
        }

        val lines = getNpcHologramLines(language).toMutableList()
        val remaining = maxNpcHologramLines - lines.size
        if (remaining <= 0) {
            return -1
        }

        val startIndex = lines.size
        lines.addAll(normalized.take(remaining))
        setNpcHologramLines(language, lines)
        return startIndex
    }

    fun addNpcHologramLines(linesToAdd: List<Any?>): Int {
        return addNpcHologramLines(getDefaultLanguage(), linesToAdd)
    }

    fun updateNpcHologramLine(language: String, index: Int, line: Any?): Boolean {
        val lines = getNpcHologramLines(language).toMutableList()
        if (index !in lines.indices) return false

        lines[index] = line
        setNpcHologramLines(language, lines)
        return true
    }

    fun updateNpcHologramLine(index: Int, line: Any?): Boolean {
        return updateNpcHologramLine(getDefaultLanguage(), index, line)
    }

    fun removeNpcHologramLine(language: String, index: Int): Any? {
        val lines = getNpcHologramLines(language).toMutableList()
        if (index !in lines.indices) return null

        val removed = lines.removeAt(index)
        setNpcHologramLines(language, lines)
        return removed
    }

    fun removeNpcHologramLine(index: Int): Any? {
        return removeNpcHologramLine(getDefaultLanguage(), index)
    }

    fun moveNpcHologramLine(language: String, fromIndex: Int, toIndex: Int): Boolean {
        val lines = getNpcHologramLines(language).toMutableList()
        if (fromIndex !in lines.indices) return false
        if (toIndex !in lines.indices) return false
        if (fromIndex == toIndex) return true

        val line = lines.removeAt(fromIndex)
        lines.add(toIndex.coerceIn(0, lines.size), line)
        setNpcHologramLines(language, lines)
        return true
    }

    fun moveNpcHologramLine(fromIndex: Int, toIndex: Int): Boolean {
        return moveNpcHologramLine(getDefaultLanguage(), fromIndex, toIndex)
    }

    fun resetNpcHologramLines(language: String): List<Any?> {
        return setNpcHologramLines(language, defaultNpcHologramLinesFor(language))
    }

    fun resetNpcHologramLines(): List<Any?> {
        return resetNpcHologramLines(getDefaultLanguage())
    }

    fun adjustNpcHologramOffset(delta: Double): Double {
        return setNpcHologramOffset(getNpcHologramOffset() + delta)
    }

    fun resetNpcHologramOffset(): Double {
        return setNpcHologramOffset(defaultNpcHologramOffset)
    }

    fun debug(message: String) {
        if (isDebugEnabled()) {
            plugin.logger.info("[$logPrefix] [DEBUG] $message")
        }
    }

    fun info(message: String) {
        if (isVerboseEnabled()) {
            plugin.logger.info("[$logPrefix] $message")
        }
    }

    fun warn(message: String) {
        plugin.logger.warning("[$logPrefix] $message")
    }

    fun error(message: String) {
        plugin.logger.severe("[$logPrefix] $message")
    }

    private fun normalizeDefaults(save: Boolean) {
        val yaml = config.get()
        var changed = false
        val availableLanguages = getNpcHologramLanguages()

        if (!yaml.contains("debug")) {
            yaml.set("debug", false)
            changed = true
        }

        if (!yaml.contains("verbose")) {
            yaml.set("verbose", true)
            changed = true
        }

        if (!yaml.contains("shop.enabled")) {
            yaml.set("shop.enabled", true)
            changed = true
        }

        if (!yaml.contains("start-balance")) {
            yaml.set("start-balance", defaultStartBalance)
            changed = true
        }

        if (!yaml.contains("shop.npc.name")) {
            yaml.set("shop.npc.name", defaultNpcName)
            changed = true
        }

        if (!yaml.contains("shop.npc.visibility.spawn-distance")) {
            yaml.set("shop.npc.visibility.spawn-distance", defaultNpcSpawnDistance)
            changed = true
        }

        if (!yaml.contains("shop.npc.visibility.despawn-distance")) {
            yaml.set("shop.npc.visibility.despawn-distance", defaultNpcDespawnDistance)
            changed = true
        }

        if (!yaml.contains("shop.npc.hologram")) {
            yaml.set("shop.npc.hologram", false)
            changed = true
        }

        if (!yaml.contains("shop.npc.hologram-offset")) {
            yaml.set("shop.npc.hologram-offset", defaultNpcHologramOffset)
            changed = true
        }

        availableLanguages.forEach { language ->
            when {
                !hasHologramLinesPath(language) -> {
                    writeHologramLines(language, defaultNpcHologramLinesFor(language))
                    changed = true
                }

                else -> {
                    val storedLines = readHologramLines(language)
                    if (storedLines.size > maxNpcHologramLines) {
                        writeHologramLines(language, storedLines.take(maxNpcHologramLines))
                        changed = true
                    }
                }
            }
        }

        if (changed && save) {
            config.save()
        }
    }

    private fun normalizeLanguageCode(language: String): String {
        return language.trim().lowercase(Locale.ROOT)
    }

    private fun defaultNpcHologramLinesFor(language: String): List<Any?> {
        return when (normalizeLanguageCode(language)) {
            "en_us" -> listOf(
                "&eClick to open the shop",
                "&7VoxyPoints"
            )

            else -> listOf(
                "&eClique para abrir a loja",
                "&7VoxyPoints"
            )
        }
    }
}
