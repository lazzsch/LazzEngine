package net.lazz.core.api

import net.lazz.api.service.UserApi
import net.lazz.api.service.UserServiceApi
import net.lazz.core.services.user.User
import net.lazz.core.services.user.UserService
import java.util.UUID

class ApiUserServiceAdapter(
    private val core: UserService
) : UserServiceApi {

    override fun get(uuid: UUID): UserApi? = core.get(uuid)?.let(::ApiUserAdapter)

    override fun getLoaded(uuid: UUID): UserApi? = core.getLoaded(uuid)?.let(::ApiUserAdapter)

    override fun getAll(): Collection<UserApi> = core.getAll().map(::ApiUserAdapter)

    override fun getLanguage(uuid: UUID): String = core.getLanguage(uuid)
}

internal class ApiUserAdapter(
    private val core: User
) : UserApi {

    override val uuid: UUID get() = core.uuid
    override val loaded: Boolean get() = core.loaded

    override fun getName(): String = core.getName()

    override fun getLanguage(): String = core.getLanguage()

    override fun setLanguage(language: String) = core.setLanguage(language)

    override fun <T : Any> get(id: String): T? = core.get<T>(id)

    override fun set(id: String, value: Any) = core.set(id, value)

    override fun has(id: String): Boolean = core.has(id)

    override fun remove(id: String) = core.remove(id)

    override fun coreGetMsg(key: String, vararg placeholders: Pair<String, Any>): String {
        return core.coreGetMsg(key, *placeholders)
    }
}
