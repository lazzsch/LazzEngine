package net.lazz.core.services.module.api

interface ModuleApiProvider<T : Any> {
    val apiKey: ModuleApiKey<T>
}
