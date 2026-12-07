package net.lazz.core.registry

import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass

object ServiceRegistry {

    private val services = ConcurrentHashMap<KClass<*>, Any>()

    // ================= REGISTER =================

    fun <T : Any> register(type: KClass<T>, instance: T) {
        services[type] = instance
    }

    fun <T : Any> registerIfAbsent(type: KClass<T>, instance: T): T {
        return services.getOrPut(type) { instance } as T
    }

    inline fun <reified T : Any> register(instance: T) {
        register(T::class, instance)
    }

    // ================= GET =================

    @Suppress("UNCHECKED_CAST")
    operator fun <T : Any> get(type: KClass<T>): T {
        return services[type] as? T
            ?: throw IllegalStateException("Service ${type.simpleName} not registered")
    }

    inline fun <reified T : Any> get(): T {
        return get(T::class)
    }

    // ================= GET OR NULL =================

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getOrNull(type: KClass<T>): T? {
        return services[type] as? T
    }

    inline fun <reified T : Any> getOrNull(): T? {
        return getOrNull(T::class)
    }

    // ================= HAS =================

    fun has(type: KClass<*>): Boolean {
        return services.containsKey(type)
    }

    inline fun <reified T : Any> has(): Boolean {
        return has(T::class)
    }

    // ================= CLEAR =================

    fun clear() {
        services.clear()
    }
}