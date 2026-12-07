package net.lazz.core.services.module.api

@Deprecated("Use a typed contract + ModuleApiProvider<T> instead of the string bridge")
interface ModuleCallable {
    fun call(method: String, vararg args: Any?): Any?
}