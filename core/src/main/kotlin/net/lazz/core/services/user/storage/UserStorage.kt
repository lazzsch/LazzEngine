package net.lazz.core.services.user.storage

import net.lazz.core.services.user.User
import net.lazz.core.services.user.repository.adapter.DataDocument
import net.minecraft.locale.Language
import java.util.UUID

interface UserStorage {

    fun load(uuid: UUID, name: String, premium: Boolean, language: String): Triple<User, DataDocument, DataDocument>

    fun save(user: User, global: DataDocument, server: DataDocument)

    fun createGlobal(uuid: UUID, name: String, premium: Boolean, language: String): DataDocument

    fun createServer(uuid: UUID): DataDocument

    fun findGlobal(uuid: UUID): DataDocument?

    fun supportsServer(): Boolean

    fun evict(uuid: UUID) {}
}
