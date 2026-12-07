package net.lazz.core.services.module.service.userdata

import net.lazz.core.Core
import net.lazz.core.services.log.ServiceLogger
import net.lazz.core.services.module.model.ModuleModel
import net.lazz.core.services.module.service.container.ModuleServiceContainer
import net.lazz.core.services.module.service.injector.ModuleDependencyInjector
import net.lazz.core.services.user.data.UserDataProvider
import net.lazz.core.services.user.data.UserDataProviderRegistry
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.jar.JarFile
import kotlin.reflect.KClass

object UserDataProviderScanner {

    private val registeredIds = ConcurrentHashMap<String, String>() // id -> moduleId

    fun unregisterModule(moduleId: String) {
        registeredIds.entries.removeIf { (_, owner) -> owner == moduleId }
    }

    fun clear() {
        registeredIds.clear()
    }

    fun scanAndReturn(
        plugin: Core,
        jarFile: File,
        basePackage: String,
        container: ModuleServiceContainer,
        classLoader: ClassLoader,
        module: ModuleModel
    ): List<Pair<KClass<*>, UserDataProvider<*>>> {

        val logger = ServiceLogger(plugin.logService, "ModuleService")

        val providers = mutableListOf<Pair<KClass<*>, UserDataProvider<*>>>()

        val path = basePackage.replace(".", "/")
        val moduleId = module.id.lowercase()

        var totalTime = 0L
        var totalLoaded = 0
        val failures = mutableListOf<String>()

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

                        val annotation = clazz.getAnnotation(UserData::class.java)
                            ?: return@forEach

                        if (!UserDataProvider::class.java.isAssignableFrom(clazz)) {
                            logger.debug("[Module:$moduleId] ${clazz.name} has @UserData but does not implement UserDataProvider")
                            return@forEach
                        }

                        val start = System.currentTimeMillis()

                        val instance = ModuleDependencyInjector
                            .create(clazz, container, module) as UserDataProvider<*>

                        // ================= GENERIC TYPE =================

                        val genericType = clazz.genericInterfaces
                            .mapNotNull { it as? java.lang.reflect.ParameterizedType }
                            .firstOrNull {
                                (it.rawType as? Class<*>)?.let { raw ->
                                    UserDataProvider::class.java.isAssignableFrom(raw)
                                } == true
                            }
                            ?.actualTypeArguments
                            ?.firstOrNull() as? Class<*>

                        if (genericType == null) {
                            logger.warn("[Module:$moduleId] Could not detect type of ${clazz.simpleName}")
                            return@forEach
                        }

                        val kType: KClass<*> = genericType.kotlin

                        // ================= ID =================

                        val id = annotation.id
                            .ifEmpty { kType.simpleName!!.lowercase() }
                            .lowercase()

                        // ================= DUPLICATE CHECK =================

                        val existingModule = registeredIds.put(id, moduleId)

                        if (existingModule != null && existingModule != moduleId) {
                            logger.warn(
                                "[Module:$moduleId] Duplicate UserData ID '$id' already registered by module '$existingModule' — overriding"
                            )
                        }

                        @Suppress("UNCHECKED_CAST")
                        val castedProvider = instance as UserDataProvider<Any>

                        @Suppress("UNCHECKED_CAST")
                        val castedType = kType as KClass<Any>

                        // ================= REGISTER =================

                        UserDataProviderRegistry.register(
                            castedType,
                            castedProvider,
                            moduleId
                        )

                        providers.add(kType to instance)

                        val duration = System.currentTimeMillis() - start
                        totalTime += duration
                        totalLoaded++

                        logger.debug(
                            "[Module:$moduleId] UserData registered: ${clazz.simpleName} " +
                                    "(type=${kType.simpleName}, id=$id, ${duration}ms)"
                        )

                    } catch (ex: Exception) {
                        failures += "$className (${ex.message})"
                        logger.warn("[Module:$moduleId] Failed to register provider: $className (${ex.message})")
                        ex.printStackTrace()
                    }
                }
        }

        // ================= SUMMARY =================

        if (totalLoaded > 0) {
            logger.info("[Module:$moduleId] Loaded $totalLoaded UserData providers in ${totalTime}ms")
        }

        if (failures.isNotEmpty()) {
            throw IllegalStateException(
                "Failed to register ${failures.size} provider(s): ${failures.joinToString("; ")}"
            )
        }

        return providers
    }
}
