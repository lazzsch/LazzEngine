package net.lazz.core.services.user.storage.file

import net.lazz.core.services.database.DatabaseService
import net.lazz.core.services.user.*
import net.lazz.core.services.user.domain.*
import net.lazz.core.services.user.repository.adapter.*
import net.lazz.core.services.user.repository.adapter.map.MapDocumentAdapter
import net.lazz.core.services.user.storage.UserStorage
import java.util.*

class FileUserStorage(database: DatabaseService) : UserStorage {

    private val users = database.getInternalCollection("users")

    override fun supportsServer(): Boolean = false

    override fun load(
        uuid: UUID,
        name: String,
        premium: Boolean,
        language: String
    ): Triple<User, DataDocument, DataDocument> {

        val global = users.find(uuid.toString())
            ?: createGlobal(uuid, name, premium, language)

        val user = User(
            uuid,
            uuid.toString(),
            UserProfile(name, premium),
            UserSettings(global.getString("language"))
        )

        return Triple(user, global, global)
    }

    override fun save(user: User, global: DataDocument, server: DataDocument) {
        users.update(user.uuid.toString(), global)
    }

    override fun createGlobal(uuid: UUID, name: String, premium: Boolean, language: String): DataDocument {

        val doc = MapDocumentAdapter(
            mutableMapOf(
                "uuid" to uuid.toString(),
                "name" to name,
                "premium" to premium,
                "language" to language
            )
        )

        users.insert(uuid.toString(), doc)
        return doc
    }

    override fun createServer(uuid: UUID): DataDocument {
        return MapDocumentAdapter(mutableMapOf())
    }

    override fun findGlobal(uuid: UUID): DataDocument? {
        return users.find(uuid.toString())
    }

    override fun evict(uuid: UUID) {
        users.invalidate(uuid.toString())
    }
}
