package net.lazz.core.services.user.repository

import net.lazz.core.services.database.DatabaseService
import net.lazz.core.services.user.User
import net.lazz.core.services.user.repository.adapter.DataDocument
import net.lazz.core.services.user.storage.UserStorage
import net.lazz.core.services.user.storage.UserStorageFactory
import java.util.*
import java.util.concurrent.ConcurrentHashMap

class UserRepository(database: DatabaseService) {

    private val storage: UserStorage = UserStorageFactory.create(database)

    private val cache = ConcurrentHashMap<UUID, Pair<DataDocument, DataDocument>>()

    fun loadBase(uuid: UUID, name: String, premium: Boolean, language: String): Triple<User, DataDocument, DataDocument> {

        val (user, global, server) = storage.load(uuid, name, premium, language)

        val finalServer = if (storage.supportsServer()) server else global

        cache[uuid] = global to finalServer

        return Triple(user, global, finalServer)
    }

    /**
     * SAFE: nunca explode, evita crash em async
     */
    fun getDocumentsOrNull(user: User): Pair<DataDocument, DataDocument>? {
        val pair = cache[user.uuid] ?: return null

        val (global, server) = pair

        return if (storage.supportsServer()) {
            global to server
        } else {
            global to global
        }
    }

    /**
     * Mantido para compatibilidade (se quiser usar ainda)
     */
    fun getDocuments(user: User): Pair<DataDocument, DataDocument> {
        return getDocumentsOrNull(user)
            ?: error("Documents not cached for ${user.uuid}")
    }

    fun saveDocuments(user: User, global: DataDocument, server: DataDocument) {
        storage.save(user, global, server)
    }

    fun remove(uuid: UUID) {
        cache.remove(uuid)
        storage.evict(uuid)
    }

    /**
     * Debug / segurança extra
     */
    fun isCached(uuid: UUID): Boolean {
        return cache.containsKey(uuid)
    }
}
