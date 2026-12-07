package net.lazz.core.services.user.storage.mysql

import net.lazz.core.services.database.DatabaseService
import net.lazz.core.services.user.*
import net.lazz.core.services.user.domain.*
import net.lazz.core.services.user.repository.adapter.*
import net.lazz.core.services.user.repository.adapter.map.MapDocumentAdapter
import net.lazz.core.services.user.storage.UserStorage
import java.util.*

class MysqlUserStorage(database: DatabaseService) : UserStorage {

    private val users = database.getInternalCollection("users")
    private val server = database.getInternalCollection("server")

    override fun supportsServer(): Boolean = true

    override fun load(uuid: UUID, name: String, premium: Boolean, language: String): Triple<User, DataDocument, DataDocument> {

        val global = users.find(uuid.toString()) ?: createGlobal(uuid, name, premium, language)
        val serverDoc = server.find(uuid.toString()) ?: createServer(uuid)

        val user = User(
            uuid,
            uuid.toString(),
            UserProfile(name, premium),
            UserSettings(global.getString("language"))
        )

        return Triple(user, global, serverDoc)
    }

    override fun save(user: User, global: DataDocument, server: DataDocument) {
        users.update(user.uuid.toString(), global)
        this@MysqlUserStorage.server.update(user.uuid.toString(), server)
    }

    override fun createGlobal(uuid: UUID, name: String, premium: Boolean, language: String): DataDocument {
        val doc = MapDocumentAdapter(mutableMapOf(
            "uuid" to uuid.toString(),
            "name" to name,
            "premium" to premium,
            "language" to language
        ))
        users.insert(uuid.toString(), doc)
        return doc
    }

    override fun createServer(uuid: UUID): DataDocument {
        val doc = MapDocumentAdapter(mutableMapOf(
            "_id" to uuid.toString(),
            "group" to "default",
            "money" to 0
        ))
        server.insert(uuid.toString(), doc)
        return doc
    }

    override fun findGlobal(uuid: UUID): DataDocument? {
        return users.find(uuid.toString())
    }
}
