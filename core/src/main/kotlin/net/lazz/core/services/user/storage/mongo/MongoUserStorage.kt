package net.lazz.core.services.user.storage.mongo

import net.lazz.core.services.database.DatabaseService
import net.lazz.core.services.user.*
import net.lazz.core.services.user.domain.*
import net.lazz.core.services.user.repository.adapter.DataDocument
import net.lazz.core.services.user.repository.adapter.map.MapDocumentAdapter
import net.lazz.core.services.user.storage.UserStorage
import org.bson.types.ObjectId
import java.util.*

class MongoUserStorage(private val database: DatabaseService) : UserStorage {

    private val users = database.getInternalCollection(database.getConfig().collections.global)
    private val server = database.getInternalCollection(database.getConfig().collections.server)

    override fun supportsServer(): Boolean = true

    override fun load(uuid: UUID, name: String, premium: Boolean, language: String): Triple<User, DataDocument, DataDocument> {

        val global = findGlobalDocument(uuid)
            ?: createGlobal(uuid, name, premium, language)

        val serverDoc = findServerDocument(uuid)
            ?: createServer(uuid)

        normalizeGlobalDocument(global, uuid, name, premium, language)
        normalizeServerDocument(serverDoc, uuid)

        val user = User(
            uuid,
            global.getObjectId("_id"),
            UserProfile(name, premium),
            UserSettings(global.getString("language")),
            serverDoc.getObjectId("_id")
        )

        return Triple(user, global, serverDoc)
    }

    override fun save(user: User, global: DataDocument, server: DataDocument) {
        val now = Date()

        global.set("createdAt", global.get("createdAt") ?: now)
        global.set("updatedAt", now)
        server.set("createdAt", server.get("createdAt") ?: now)
        server.set("updatedAt", now)

        users.updateById(requireObjectId(user.globalDatabaseId, "global", user.uuid), global)
        this@MongoUserStorage.server.updateById(requireObjectId(user.serverDatabaseId, "server", user.uuid), server)
    }

    override fun createGlobal(uuid: UUID, name: String, premium: Boolean, language: String): DataDocument {
        val doc = MapDocumentAdapter(buildGlobalDocument(uuid, name, premium, language))

        users.insert(uuid.toString(), doc)

        return findGlobalDocument(uuid) ?: error("Could not reload Mongo global document for $uuid after insert")
    }

    override fun createServer(uuid: UUID): DataDocument {
        val doc = MapDocumentAdapter(buildServerDocument(uuid))

        server.insert(uuid.toString(), doc)

        return findServerDocument(uuid) ?: error("Could not reload Mongo server document for $uuid after insert")
    }

    override fun findGlobal(uuid: UUID): DataDocument? {
        return findGlobalDocument(uuid)
    }

    private fun findGlobalDocument(uuid: UUID): DataDocument? {
        return users.findBy("games._minecraft.uuid", uuid.toString())
    }

    private fun findServerDocument(uuid: UUID): DataDocument? {
        return server.findBy("uuid", uuid.toString())
    }

    private fun normalizeGlobalDocument(
        global: DataDocument,
        uuid: UUID,
        name: String,
        premium: Boolean,
        language: String
    ) {
        val now = Date()

        // ================= ROOT =================

        ensureValue(global, "discordID", "")
        ensureValue(global, "__V", 0)
        ensureValue(global, "language", language)

        if (!global.contains("createdAt")) {
            global.set("createdAt", now)
        }

        if (!global.contains("updatedAt")) {
            global.set("updatedAt", now)
        }

        // ================= GAMES =================

        val games = mutableNestedMap(global.getMap("games"))
        val minecraft = mutableNestedMap(games["_minecraft"])
        val legacyModules = mutableNestedMap(minecraft.remove("modules"))

        // ================= MINECRAFT =================

        ensureNestedValue(minecraft, "uuid", uuid.toString())
        ensureNestedValue(minecraft, "username", normalizeMinecraftUsername(name))
        ensureNestedValue(minecraft, "friends", mutableListOf<Any?>())
        ensureNestedValue(minecraft, "vip", mutableListOf<Any?>())
        ensureNestedValue(minecraft, "punishments", mutableListOf<Any?>())

        legacyModules.forEach { (providerId, value) ->
            if (!minecraft.containsKey(providerId)) {
                minecraft[providerId] = value
            }
        }

        // ================= SAVE BACK =================

        games["_minecraft"] = minecraft
        global.set("games", games)
    }

    private fun normalizeServerDocument(
        serverDoc: DataDocument,
        uuid: UUID
    ) {
        val now = Date()

        ensureValue(serverDoc, "uuid", uuid.toString())
        ensureValue(serverDoc, "group", "default")
        ensureValue(serverDoc, "money", 0)
        val legacyModules = mutableNestedMap(serverDoc.getMap("modules"))
        serverDoc.remove("modules")

        legacyModules.forEach { (providerId, value) ->
            if (!serverDoc.contains(providerId)) {
                serverDoc.set(providerId, value)
            }
        }

        if (!serverDoc.contains("createdAt")) {
            serverDoc.set("createdAt", now)
        }

        if (!serverDoc.contains("updatedAt")) {
            serverDoc.set("updatedAt", now)
        }
    }

    private fun ensureValue(document: DataDocument, key: String, value: Any) {
        if (!document.contains(key)) {
            document.set(key, value)
        }
    }

    private fun ensureNestedValue(map: MutableMap<String, Any?>, key: String, value: Any) {
        if (!map.containsKey(key) || map[key] == null) {
            map[key] = value
        }
    }

    private fun mutableNestedMap(value: Any?): MutableMap<String, Any?> {
        val map = value as? Map<*, *> ?: return mutableMapOf()
        val nested = mutableMapOf<String, Any?>()

        map.forEach { (key, nestedValue) ->
            if (key is String) {
                nested[key] = nestedValue
            }
        }

        return nested
    }

    private fun buildGlobalDocument(
        uuid: UUID,
        name: String,
        premium: Boolean,
        language: String
    ): MutableMap<String, Any?> {
        val now = Date()
        val minecraftUsername = normalizeMinecraftUsername(name)

        return mutableMapOf(
            "discordID" to "",
            "__V" to 0,
            "createdAt" to now,
            "updatedAt" to now,
            "games" to mutableMapOf(
                "_minecraft" to mutableMapOf(
                    "uuid" to uuid.toString(),
                    "username" to minecraftUsername,
                    "friends" to mutableListOf<Any?>(),
                    "vip" to mutableListOf<Any?>(),
                    "punishments" to mutableListOf<Any?>()
                )
            ),
            "language" to language
        )
    }

    private fun buildServerDocument(uuid: UUID): MutableMap<String, Any?> {
        val now = Date()

        return mutableMapOf(
            "uuid" to uuid.toString(),
            "group" to "default",
            "money" to 0,
            "createdAt" to now,
            "updatedAt" to now
        )
    }

    private fun requireObjectId(value: String?, label: String, uuid: UUID): String {
        if (value == null || !ObjectId.isValid(value)) {
            error("Missing valid $label Mongo document id for $uuid")
        }

        return value
    }

    private fun normalizeMinecraftUsername(name: String): String {
        return name.trim().removeSuffix("*")
    }
}
