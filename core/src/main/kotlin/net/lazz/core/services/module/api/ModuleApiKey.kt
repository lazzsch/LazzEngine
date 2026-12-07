package net.lazz.core.services.module.api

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

    override fun toString(): String {
        return name
    }
}

inline fun <reified T : Any> moduleApiKey(name: String): ModuleApiKey<T> {
    return ModuleApiKey(name, T::class)
}
