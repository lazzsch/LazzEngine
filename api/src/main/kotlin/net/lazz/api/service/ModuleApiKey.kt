package net.lazz.api.service

import java.util.Locale
import kotlin.reflect.KClass

class ModuleApiKey<T : Any>(
    name: String,
    val type: KClass<T>
) {
    val name: String = name.lowercase(Locale.ROOT)

    init {
        require(name.isNotBlank()) { "Module API name cannot be blank" }
        require(name == this.name) { "Module API name must be lowercase: use '${this.name}'" }
    }

    override fun toString(): String = name
}

inline fun <reified T : Any> moduleApiKey(name: String): ModuleApiKey<T> {
    return ModuleApiKey(name, T::class)
}

interface ModuleApiProvider<T : Any> {
    val apiKey: ModuleApiKey<T>
}

@Deprecated("Use a typed contract + ModuleApiProvider<T>")
interface ModuleCallable {
    fun call(method: String, vararg args: Any?): Any?
}
