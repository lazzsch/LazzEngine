package net.lazz.modules.moneyexample

import net.lazz.core.services.file.FileService
import net.lazz.core.services.module.api.ModuleApiProvider
import net.lazz.core.services.module.api.ModuleCallable
import net.lazz.core.services.module.api.annotation.ModuleAPI
import net.lazz.core.services.module.api.moduleApiKey
import net.lazz.core.services.user.UserService
import java.util.UUID

@ModuleAPI("moneyexampleservice")
class MoneyexampleService(
    private val userService: UserService,
    fileService: FileService
) : ModuleCallable, ModuleApiProvider<MoneyexampleService> {

    companion object {
        val KEY = moduleApiKey<MoneyexampleService>("moneyexampleservice")
    }

    override val apiKey = KEY

    private val config = fileService.getYaml("modules/moneyexample/config.yml")

    fun get(uuid: UUID): Int {
        val user = userService.getLoaded(uuid) ?: return 0
        return user.getOrThrow<MoneyData>().balance
    }

    fun add(uuid: UUID, value: Int) {
        val user = userService.getLoaded(uuid) ?: return
        val money = user.getOrThrow<MoneyData>()
        money.balance += value
    }

    fun set(uuid: UUID, value: Int) {
        val user = userService.getLoaded(uuid) ?: return
        val money = user.getOrThrow<MoneyData>()
        money.balance = value
    }

    fun getStartBalance(): Int {
        return config.get().getInt("start-balance")
    }

    override fun call(method: String, vararg args: Any?): Any? {
        return when (method) {
            "get" -> get(args[0] as UUID)
            "add" -> {
                add(args[0] as UUID, args[1] as Int)
                null
            }
            "set" -> {
                set(args[0] as UUID, args[1] as Int)
                null
            }
            else -> null
        }
    }
}
