package net.lazz.core.scanner

import net.lazz.core.Core
import net.lazz.core.registry.ServiceRegistry
import net.lazz.core.annotation.*
import net.lazz.core.injector.DependencyInjector
import net.lazz.core.injector.IServiceContainer
import java.lang.reflect.Method
import java.util.jar.JarFile
import kotlin.reflect.KClass

class ServiceScanner(
    private val plugin: Core,
    private val registry: ServiceRegistry,
    private val container: IServiceContainer
) {

    private val basePackage = plugin.javaClass.packageName.replace(".", "/") + "/services"

    private val loadMethods = mutableListOf<Pair<Any, Method>>()
    private val enableMethods = mutableListOf<Pair<Any, Method>>()
    private val disableMethods = mutableListOf<Pair<Any, Method>>()
    private val scannedInstances = mutableListOf<Any>()

    fun scan() {

        val startTotal = System.currentTimeMillis()

        val jarUrl = plugin.javaClass.protectionDomain.codeSource.location
        val classes = JarFile(jarUrl.toURI().path).use { jar ->
            jar.entries().asSequence()
                .filter { it.name.endsWith(".class") }
                .filter { it.name.startsWith(basePackage) }
                .map { it.name.replace("/", ".").removeSuffix(".class") }
                .mapNotNull { loadServiceClass(it) }
                .toList()
        }

        plugin.debug("Found ${classes.size} service classes")

        val sorted = sortByDependencies(classes)

        var loaded = 0
        var totalTime = 0L

        sorted.forEach { clazz ->

            val kClass = clazz.kotlin as KClass<Any>

            val start = System.currentTimeMillis()

            val instance = if (registry.has(kClass)) {
                val existing = registry[kClass]
                plugin.debug("Reusing service: ${clazz.simpleName}")
                existing
            } else {
                val created = DependencyInjector.create(clazz, container)
                registry.register(kClass, created)
                registerApiInterfaces(created)
                plugin.debug("Loaded service: ${clazz.simpleName}")
                created
            }
            if (scannedInstances.none { it === instance }) scannedInstances += instance

            val duration = System.currentTimeMillis() - start
            totalTime += duration
            loaded++

            plugin.debug("Service ready: ${clazz.simpleName} (${duration}ms)")

            registerLifecycle(instance)
        }

        runLoadLifecycle()

        val totalDuration = System.currentTimeMillis() - startTotal

        plugin.logger.info("Service scan completed: $loaded services in ${totalDuration}ms (init=${totalTime}ms)")
    }

    fun enableAll() {
        plugin.debug("Running OnEnable lifecycle")
        runEnableLifecycle()
    }

    fun shutdown() {
        plugin.debug("Running OnDisable lifecycle")
        runDisableLifecycle()
    }

    private fun registerApiInterfaces(instance: Any) {
        instance.javaClass.interfaces
            .filter { it.packageName.startsWith("net.lazz.api") }
            .forEach { apiInterface ->
                @Suppress("UNCHECKED_CAST")
                registry.register(apiInterface.kotlin as KClass<Any>, instance)
            }
    }

    private fun loadServiceClass(name: String): Class<*>? {        return try {
            val clazz = Class.forName(name)

            if (
                clazz.isAnnotationPresent(Service::class.java) &&
                !clazz.isInterface &&
                !clazz.isEnum &&
                !clazz.isAnnotation &&
                !clazz.isSynthetic
            ) clazz else null

        } catch (_: Exception) {
            null
        }
    }

    private fun sortByDependencies(classes: List<Class<*>>): List<Class<*>> {

        val sorted = mutableListOf<Class<*>>()
        val visited = mutableSetOf<Class<*>>()

        fun visit(clazz: Class<*>) {

            if (visited.contains(clazz)) return
            visited.add(clazz)

            val depends = clazz.getAnnotation(DependsOn::class.java)

            depends?.value?.forEach { dep: KClass<*> ->

                val dependency = classes.find { it == dep.java }

                if (dependency != null) {
                    plugin.debug("Dependency: ${clazz.simpleName} -> ${dependency.simpleName}")
                    visit(dependency)
                } else {
                    plugin.logger.warning("Missing dependency: ${dep.simpleName} in ${clazz.simpleName}")
                }
            }

            sorted.add(clazz)
        }

        classes.forEach { visit(it) }

        return sorted
    }

    private fun registerLifecycle(instance: Any) {

        instance::class.java.declaredMethods.forEach { method ->

            if (method.isAnnotationPresent(OnLoad::class.java)) {
                method.isAccessible = true
                loadMethods.add(instance to method)
            }

            if (method.isAnnotationPresent(OnEnable::class.java)) {
                method.isAccessible = true
                enableMethods.add(instance to method)
            }

            if (method.isAnnotationPresent(OnDisable::class.java)) {
                method.isAccessible = true
                disableMethods.add(instance to method)
            }
        }
    }

    private fun runLoadLifecycle() {
        ServiceHookRunner.runLoad(loadMethods, disableMethods) { failure ->
            plugin.logger.severe("Core service initialization failed in @OnLoad: ${failure.message}")
            plugin.captureDiagnostic(
                severity = net.lazz.api.diagnostics.DiagnosticSeverity.CRITICAL,
                message = "Core service initialization failed in @OnLoad",
                throwable = failure,
                service = "CoreServices",
                operation = "onLoad",
                category = "service-load"
            )
            scannedInstances.asReversed().filterIsInstance<AutoCloseable>().forEach { resource ->
                try {
                    resource.close()
                } catch (closeFailure: Throwable) {
                    failure.addSuppressed(closeFailure)
                }
            }
            registry.clear()
            container.clear()
            loadMethods.clear()
            enableMethods.clear()
            disableMethods.clear()
            scannedInstances.clear()
        }
    }

    private fun runEnableLifecycle() {
        enableMethods.forEach { (instance, method) ->
            val serviceName = instance::class.java.simpleName
            try {
                method.invoke(instance)
                plugin.diagnosticsOrNull()?.onServiceLifecycle(serviceName, "ENABLED")
            } catch (ex: Exception) {
                val cause = (ex as? java.lang.reflect.InvocationTargetException)?.targetException ?: ex
                plugin.logger.severe("Error in OnEnable of $serviceName: ${cause.message}")
                plugin.captureDiagnostic(
                    severity = net.lazz.api.diagnostics.DiagnosticSeverity.CRITICAL,
                    message = "Core service @OnEnable failed",
                    throwable = cause,
                    service = serviceName,
                    operation = "onEnable",
                    category = "service-start"
                )
                plugin.diagnosticsOrNull()?.onServiceLifecycle(serviceName, "FAILED")
                throw cause
            }
        }
    }

    private fun runDisableLifecycle() {
        disableMethods.reversed().forEach { (instance, method) ->
            val serviceName = instance::class.java.simpleName
            try {
                method.invoke(instance)
                plugin.diagnosticsOrNull()?.onServiceLifecycle(serviceName, "DISABLED")
            } catch (ex: Exception) {
                val cause = (ex as? java.lang.reflect.InvocationTargetException)?.targetException ?: ex
                plugin.logger.severe("Error in OnDisable of $serviceName: ${cause.message}")
                plugin.captureDiagnostic(
                    severity = net.lazz.api.diagnostics.DiagnosticSeverity.ERROR,
                    message = "Core service @OnDisable failed",
                    throwable = cause,
                    service = serviceName,
                    operation = "onDisable",
                    category = "service-disable"
                )
            }
        }
    }
}
