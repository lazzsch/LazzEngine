package net.lazz.core.services.language

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import net.lazz.core.Core
import net.lazz.core.annotation.DependsOn
import net.lazz.core.annotation.OnLoad
import net.lazz.core.annotation.Service
import net.lazz.core.services.file.FileService
import net.lazz.core.services.log.ServiceLogger
import java.util.concurrent.ConcurrentHashMap

@Service
@DependsOn(FileService::class)
class LanguageService(
    private val plugin: Core,
    private val fileService: FileService
) : net.lazz.api.service.LanguageServiceApi {

    private val languages = ConcurrentHashMap<String, JsonObject>()
    private val moduleLanguages = ConcurrentHashMap<String, MutableMap<String, JsonObject>>()

    private val logger = ServiceLogger(plugin.logService, "LanguageService")

    override var defaultLanguage = "pt_br"

    // ================= LOAD =================

    @OnLoad
    fun load() {

        logger.debug("Starting language loading")

        val config = plugin.getCoreConfig()
        defaultLanguage = config.getString("language-default")?.lowercase() ?: "pt_br"

        loadFolder("core", messagesPath("core"))

        if (!languages.containsKey(defaultLanguage)) {
            logger.warn("Default language '$defaultLanguage' not found, falling back to pt_br")
            defaultLanguage = "pt_br"
        }

        val modules = fileService.getFilesInDirectory("modules")
            .mapNotNull { it.split("/").getOrNull(1) }
            .distinct()

        logger.debug("Detected modules: ${modules.size}")

        modules.forEach { moduleId ->
            loadFolder(moduleId, messagesPath(moduleId))
        }

        logger.debug("Loading finished (${languages.size} global languages)")
    }

    private fun loadFolder(moduleId: String, path: String) {

        val files = fileService.getFilesInDirectory(path)

        if (files.isEmpty()) {
            logger.debug("No files found in: $path")
            return
        }

        logger.debug("Loading folder: $path (${files.size} files)")

        val moduleMap = moduleLanguages.computeIfAbsent(moduleId) {
            ConcurrentHashMap()
        }

        var loaded = 0

        files.forEach { filePath ->

            if (!filePath.endsWith(".json")) return@forEach

            try {
                val file = fileService.getJson(filePath).ensureDefaults()

                val langCode = filePath.substringAfterLast("/")
                    .removeSuffix(".json")
                    .lowercase()

                val json = file.json()

                moduleMap[langCode] = json

                val existing = languages[langCode]
                if (existing != null) {
                    merge(existing, json)
                } else {
                    languages[langCode] = json.deepCopy()
                }

                loaded++

            } catch (ex: Exception) {
                logger.error("Error loading language: $filePath -> ${ex.message}")
                ex.printStackTrace()
            }
        }

        logger.debug("Module $moduleId loaded ($loaded languages)")
    }

    // ================= UNLOAD =================

    override fun unloadModule(moduleId: String) {

        logger.debug("Unloading language module: $moduleId")

        val removed = moduleLanguages.remove(moduleId)

        if (removed == null) {
            logger.debug("Unload ignored (no language found): $moduleId")
            return
        }

        logger.debug("Removed module $moduleId (${removed.size} languages)")

        if (moduleLanguages.isEmpty()) {
            languages.clear()
            logger.debug("All languages unloaded")
            return
        }

        logger.debug("Rebuilding (${moduleLanguages.size} remaining modules)")

        val rebuilt = ConcurrentHashMap<String, JsonObject>()
        var merges = 0

        moduleLanguages.values.forEach { moduleMap ->
            moduleMap.forEach { (lang, json) ->

                val existing = rebuilt[lang]

                if (existing != null) {
                    merge(existing, json)
                    merges++
                } else {
                    rebuilt[lang] = json.deepCopy()
                }
            }
        }

        languages.clear()
        languages.putAll(rebuilt)

        logger.debug("Rebuild complete: ${rebuilt.size} languages, $merges merges")
    }

    override fun reloadModule(moduleId: String) {

        logger.debug("Reloading language module: $moduleId")

        val path = messagesPath(moduleId)
        val files = fileService.getFilesInDirectory(path)

        if (files.isEmpty()) {
            logger.debug("Reload ignored (no files): $moduleId")
            unloadModule(moduleId)
            return
        }

        logger.debug("Files found: ${files.size} ($moduleId)")

        unloadModule(moduleId)
        loadFolder(moduleId, path)

        logger.debug("Reload complete: $moduleId")
    }

    fun getAvailableLanguages(moduleId: String): Set<String> {
        return moduleLanguages[moduleId]
            ?.keys
            ?.map { it.lowercase() }
            ?.toSet()
            .orEmpty()
    }

    fun hasLanguage(moduleId: String, lang: String): Boolean {
        if (lang.isBlank()) return false
        return moduleLanguages[moduleId]?.containsKey(lang.lowercase()) == true
    }

    private fun messagesPath(moduleId: String): String {
        return if (moduleId.equals("core", ignoreCase = true)) {
            "messages"
        } else {
            "modules/$moduleId/messages"
        }
    }

    // ================= MERGE =================

    private fun merge(base: JsonObject, extra: JsonObject) {
        for ((key, value) in extra.entrySet()) {
            if (!base.has(key)) {
                base.add(key, value)
            } else if (value.isJsonObject && base.get(key).isJsonObject) {
                merge(base.getAsJsonObject(key), value.asJsonObject)
            }
        }
    }

    // ================= GET =================

    override fun getMessage(
        moduleId: String,
        lang: String,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String {

        val json = resolveLanguage(moduleId, lang)

        if (json == null) {
            logger.debug("Language not found: module=$moduleId lang=$lang")
            return "§cMissing: $key"
        }

        val element = resolveElement(json, key)

        if (element == null) {
            logger.debug("Key not found: $key (lang=$lang module=$moduleId)")
            return "§cMissing: $key"
        }

        val raw = if (element.isJsonArray) {
            element.asJsonArray.firstOrNull()?.asString
                ?: return "§cEmpty list: $key"
        } else {
            element.asString
        }

        var result = raw
        for ((k, v) in placeholders) {
            result = result.replace("{$k}", v.toString())
        }

        return result.replace("&", "§")
    }

    override fun getMessageList(
        moduleId: String,
        lang: String,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): List<String> {

        val json = resolveLanguage(moduleId, lang)

        if (json == null) {
            logger.debug("Language not found (list): module=$moduleId lang=$lang")
            return listOf("§cMissing: $key")
        }

        val element = resolveElement(json, key)

        if (element == null) {
            logger.debug("List not found: $key (lang=$lang)")
            return listOf("§cMissing: $key")
        }

        val list = if (!element.isJsonArray) {
            listOf(element.asString)
        } else {
            element.asJsonArray.mapNotNull {
                if (!it.isJsonPrimitive) null else it.asString
            }
        }

        return list.map { line ->
            var result = line
            for ((k, v) in placeholders) {
                result = result.replace("{$k}", v.toString())
            }
            result.replace("&", "§")
        }
    }

    fun formatQuantity(
        moduleId: String,
        lang: String,
        baseKey: String,
        amount: Int,
        vararg placeholders: Pair<String, Any>
    ): String {
        val key = if (amount == 1) "$baseKey.one" else "$baseKey.other"
        return getMessage(moduleId, lang, key, "count" to amount, *placeholders)
    }

    // ================= RESOLVE =================

    private fun resolveLanguage(moduleId: String, lang: String): JsonObject? {

        val moduleMap = moduleLanguages[moduleId]

        val result = when {
            moduleMap?.containsKey(lang) == true -> moduleMap[lang]
            moduleMap?.containsKey(defaultLanguage) == true -> moduleMap[defaultLanguage]
            languages.containsKey(lang) -> languages[lang]
            else -> languages[defaultLanguage]
        }

        if (result == null) {
            logger.debug("Fallback failed: module=$moduleId lang=$lang")
        }

        return result
    }

    private fun resolveElement(json: JsonObject?, key: String): JsonElement? {
        if (json == null) return null

        var current: JsonElement = json

        for (part in key.split(".")) {
            if (!current.isJsonObject) return null
            current = current.asJsonObject.get(part) ?: return null
        }

        return current
    }
}
