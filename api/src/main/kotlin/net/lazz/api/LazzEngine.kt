package net.lazz.api

import org.bukkit.plugin.java.JavaPlugin
import java.io.File
import kotlin.reflect.KClass

/**
 * Public engine surface. The Core plugin implements this interface; modules only need
 * this artifact, never the Core implementation jar.
 */
interface LazzEngine {

    val plugin: JavaPlugin

    val dataDirectory: File

    fun <T : Any> serviceOrNull(type: KClass<T>): T?

    fun <T : Any> requireService(type: KClass<T>): T

    fun modules(): ModuleManager
}

/**
 * Stable operations a module may use against the module manager. The concrete manager
 * remains in the Core.
 */
interface ModuleManager {
    fun isEnabled(id: String): Boolean

    fun isLoaded(id: String): Boolean

    fun <T : Any> serviceOrNull(contract: Class<T>, consumer: String? = null): T?

    fun healthReport(): String
}
