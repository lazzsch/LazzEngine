package net.lazz.core.services.module.service.scanner

import net.lazz.core.Core
import net.lazz.core.services.log.ServiceLogger
import net.lazz.core.services.module.AbstractModule
import net.lazz.core.services.module.api.ModuleApiProvider
import net.lazz.core.services.module.api.annotation.ModuleAPI
import net.lazz.core.services.module.model.ModuleModel
import net.lazz.core.services.module.service.ModuleService
import net.lazz.core.services.module.service.container.ModuleServiceContainer
import net.lazz.core.services.module.service.injector.ModuleDependencyInjector
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.jar.JarFile

object ModuleServiceScanner {

    private val registeredApis = ConcurrentHashMap<String, String>() // api -> moduleId

    fun unregisterModule(moduleId: String) {
        registeredApis.entries.removeIf { (_, owner) -> owner == moduleId }
    }

    fun clear() {
        registeredApis.clear()
    }

    fun registerServices(
        plugin: Core,
        jarFile: File,
        basePackage: String,
        container: ModuleServiceContainer,
        classLoader: ClassLoader,
        module: ModuleModel
    ) {

        val path = basePackage.replace(".", "/")

        val context = container.manager.moduleContexts[container.moduleId.lowercase()]
            ?: (module as? AbstractModule)?.context
            ?: throw IllegalStateException("Module has no context: ${module.javaClass.simpleName}")

        val logger = ServiceLogger(plugin.logService, "ModuleService")

        fun log(msg: String) {
            logger.info("[Module:${context.moduleId}] $msg")
        }

        fun debugLog(msg: String) {
            logger.debug("[DEBUG] [Module:${context.moduleId}] $msg")
        }

        fun error(msg: String) {
            logger.error("[Module:${context.moduleId}] $msg")
        }

        fun warn(msg: String) {
            logger.warn("[Module:${context.moduleId}] $msg")
        }

        var totalLoaded = 0
        var totalTime = 0L
        val failures = mutableListOf<String>()

        // ================= SCAN =================

        JarFile(jarFile).use { jar ->

            jar.entries().asSequence()
                .filter { it.name.endsWith(".class") }
                .filter { it.name.startsWith("$path/") }
                .forEach { entry ->

                    val className = entry.name
                        .replace("/", ".")
                        .removeSuffix(".class")

                    try {

                        val clazz = Class.forName(className, true, classLoader)

                        val apiAnnotation = clazz.getAnnotation(ModuleAPI::class.java)
                        val apiAnnotationPublic = clazz.getAnnotation(net.lazz.api.service.annotation.ModuleAPI::class.java)

                        if (apiAnnotation == null && apiAnnotationPublic == null) return@forEach

                        val rawName = apiAnnotation?.value ?: apiAnnotationPublic!!.value
                        val normalized = rawName.lowercase(Locale.ROOT)

                        if (rawName != normalized) {
                            throw IllegalStateException(
                                "Invalid API '${clazz.name}': \"$rawName\". Use \"$normalized\" (lowercase required)."
                            )
                        }

                        if (rawName.isBlank()) {
                            error("Invalid API (empty name): ${clazz.name}")
                            return@forEach
                        }

                        val start = System.currentTimeMillis()

                        val instance = ModuleDependencyInjector.create(clazz, container, module)

                        if (instance is ModuleApiProvider<*> && instance.apiKey.name != rawName) {
                            throw IllegalStateException(
                                "Invalid API key for ${clazz.name}: annotation uses '$rawName' but provider uses '${instance.apiKey.name}'"
                            )
                        }

                        val apiProvider = instance as? net.lazz.api.service.ModuleApiProvider<*>
                        if (apiProvider != null && apiProvider.apiKey.name != rawName) {
                            throw IllegalStateException(
                                "Invalid API key for ${clazz.name}: annotation uses '$rawName' but provider uses '${apiProvider.apiKey.name}'"
                            )
                        }

                        // ================= DUPLICATE CHECK =================

                        val existingModule = registeredApis.put(rawName, container.moduleId)

                        if (existingModule != null && existingModule != container.moduleId) {
                            warn("API '$rawName' already registered by '$existingModule' — overriding")
                        }

                        // ================= TYPED REGISTRATION =================

                        if (instance is ModuleApiProvider<*>) {
                            @Suppress("UNCHECKED_CAST")
                            val key = instance.apiKey as net.lazz.core.services.module.api.ModuleApiKey<Any>

                            if (!java.lang.reflect.Modifier.isPublic(key.type.java.modifiers)) {
                                throw IllegalStateException(
                                    "API '${key.name}' contract ${key.type.java.name} must be public"
                                )
                            }

                            val manager = plugin.services.get<net.lazz.core.services.module.ModuleService>()
                            @Suppress("UNCHECKED_CAST")
                            manager.typedServices.register(
                                contract = key.type.java as Class<Any>,
                                instance = instance,
                                owner = container.moduleId,
                                version = manager.getDescription(container.moduleId)?.version ?: "0.0.0",
                                generation = manager.generationOf(container.moduleId)
                            )
                        } else if (apiProvider != null) {
                            val key = apiProvider.apiKey
                            if (!java.lang.reflect.Modifier.isPublic(key.type.java.modifiers)) {
                                throw IllegalStateException(
                                    "API '${key.name}' contract ${key.type.java.name} must be public"
                                )
                            }
                            val manager = plugin.services.get<net.lazz.core.services.module.ModuleService>()
                            @Suppress("UNCHECKED_CAST")
                            manager.typedServices.register(
                                contract = key.type.java as Class<Any>,
                                instance = instance,
                                owner = container.moduleId,
                                version = manager.getDescription(container.moduleId)?.version ?: "0.0.0",
                                generation = manager.generationOf(container.moduleId)
                            )
                        }

                        // ================= REGISTRATION =================

                        context.namedServices[rawName] = instance
                        net.lazz.core.services.module.api.ModuleAPI.registerGlobal(
                            rawName,
                            instance,
                            container.moduleId
                        )

                        val duration = System.currentTimeMillis() - start
                        totalTime += duration
                        totalLoaded++

                        log("API registered: $rawName (${clazz.simpleName})")
                        debugLog("Instance created: ${clazz.name} (${duration}ms)")

                        // ================= LIFECYCLE =================

                        if (instance is ModuleService) {
                            container.manager.runModuleCallback(container.moduleId, "service-onLoad") { instance.onLoad() }
                        }

                    } catch (ex: Exception) {
                        // Registration is transactional at module-load granularity. Do
                        // not continue with a partially initialized service graph.
                        runCatching { net.lazz.core.services.module.api.ModuleAPI.unregisterAll(context.moduleId) }
                        runCatching { container.manager.typedServices.unregisterOwner(context.moduleId) }
                        runCatching { context.cleanup() }
                        registeredApis.entries.removeIf { (_, owner) -> owner.equals(context.moduleId, ignoreCase = true) }
                        throw IllegalStateException(
                            "Failed to register service $className for module ${context.moduleId}", ex
                        )
                    }
                }
        }

        // ================= SUMMARY =================

        if (totalLoaded > 0) {
            logger.info("[Module:${context.moduleId}] Loaded $totalLoaded services in ${totalTime}ms")
        }

        if (failures.isNotEmpty()) {
            throw IllegalStateException(
                "Failed to register ${failures.size} service(s): ${failures.joinToString("; ")}"
            )
        }
    }
}
