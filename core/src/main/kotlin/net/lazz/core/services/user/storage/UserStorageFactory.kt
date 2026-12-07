package net.lazz.core.services.user.storage

import net.lazz.core.services.database.DatabaseService
import net.lazz.core.services.user.storage.file.FileUserStorage
import net.lazz.core.services.user.storage.memory.MemoryUserStorage
import net.lazz.core.services.user.storage.mongo.MongoUserStorage

object UserStorageFactory {

    fun create(database: DatabaseService): UserStorage {
        return when {
            database.isMongo() -> MongoUserStorage(database)
            database.isFile() -> FileUserStorage(database)
            else -> MemoryUserStorage(database)
        }
    }
}