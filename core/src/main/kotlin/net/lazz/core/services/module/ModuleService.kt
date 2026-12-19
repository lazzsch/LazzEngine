package net.lazz.core.services.module

import net.lazz.core.Core
import net.lazz.core.CoreState
import net.lazz.core.annotation.DependsOn
import net.lazz.core.annotation.OnDisable
import net.lazz.core.annotation.OnEnable
import net.lazz.core.annotation.OnLoad
import net.lazz.core.annotation.Service
import dev.jorel.commandapi.CommandAPI
import net.lazz.core.services.file.FileObject
import net.lazz.core.services.file.FileService
import net.lazz.core.services.language.LanguageService
import net.lazz.core.services.log.ServiceLogger
import net.lazz.core.services.module.api.ModuleAPI
import net.lazz.core.services.module.command.ModuleCommand
import net.lazz.core.services.module.data.ModuleActionResult
import net.lazz.core.services.module.data.ModuleCommandInfo
import net.lazz.core.services.module.data.ModuleLoadResult
import net.lazz.core.services.module.data.ModuleView
import net.lazz.core.services.module.menu.`interface`.ModuleMenuButton
import net.lazz.core.services.module.menu.registry.ModuleMenuButtonRegistry
import net.lazz.core.services.module.model.ModuleDescription
import net.lazz.core.services.module.model.ModuleModel
import net.lazz.core.services.module.runtime.ApiCompatibilityChecker
import net.lazz.core.services.module.runtime.ModuleBackup
import net.lazz.core.services.module.runtime.ModuleBackupStore
import net.lazz.core.services.module.runtime.ModuleClassLoader
import net.lazz.core.services.module.runtime.ModuleDependencyGraph
import net.lazz.core.services.module.runtime.ModuleJarReader
import net.lazz.core.services.module.runtime.ModuleLifecycle
import net.lazz.core.services.module.runtime.ModuleLifecycleSnapshot
import net.lazz.core.services.module.runtime.ModuleResourceRegistry
import net.lazz.core.services.module.runtime.ModuleServiceRegistry
import net.lazz.core.services.module.runtime.ModuleState
import net.lazz.core.services.module.runtime.ModuleStateSnapshot
import net.lazz.core.services.module.runtime.ReloadHistory
import net.lazz.core.services.module.runtime.ReloadOutcome
import net.lazz.core.services.module.runtime.ReloadPlan
import net.lazz.core.services.module.runtime.ReloadRecord
import net.lazz.core.services.module.runtime.ReloadStrategy
import net.lazz.core.services.module.runtime.SharedApiRegistry
import net.lazz.core.services.module.runtime.SnapshotValidator
import net.lazz.core.services.module.runtime.StatefulModule
import net.lazz.core.services.module.runtime.VersionCheck
import net.lazz.core.services.module.runtime.VersionCompatibility
import net.lazz.core.services.module.service.ModuleService
import net.lazz.core.services.module.service.annotation.ModuleDepend
import net.lazz.core.services.module.service.annotation.ModulePluginDepend
import net.lazz.core.services.module.service.annotation.ModuleSoftDepend
import net.lazz.core.services.module.service.annotation.ModuleSoftPluginDepend
import net.lazz.core.services.module.service.container.ModuleServiceContainer
import net.lazz.core.services.module.service.cooldown.CooldownManager
import net.lazz.core.services.module.service.injector.ModuleDependencyInjector
import net.lazz.core.services.module.service.scanner.ModuleServiceScanner
import net.lazz.core.services.module.service.userdata.UserDataProviderScanner
import net.lazz.core.services.task.TaskService
import net.lazz.core.services.user.UserService
import net.lazz.core.services.user.data.UserDataProvider
import net.lazz.core.services.user.data.UserDataProviderRegistry
import net.lazz.core.services.smartiventory.SmartInventorySyncRegistry
import org.bukkit.Bukkit
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import java.util.jar.JarFile
import kotlin.reflect.KClass

@Service
@DependsOn(UserService::class, LanguageService::class, FileService::class, TaskService::class)
class ModuleService(
    val plugin: Core,
    private val userService: UserService,
    private val languageService: LanguageService,
    private val fileService: FileService,
    private val taskService: TaskService
) {

    // ================ SERVICES =================
    val logger = ServiceLogger(plugin.logService, "ModuleService")
    private lateinit var modulesFile: FileObject<YamlConfiguration>
    private lateinit var cooldownManager: CooldownManager

    // ================= STORAGE =================
    private val moduleConfig = ConcurrentHashMap<String, Boolean>()
    private val containers = ConcurrentHashMap<String, ModuleServiceContainer>()
    private val classLoaders = ConcurrentHashMap<String, ModuleClassLoader>()
    private val modules = ConcurrentHashMap<String, ModuleModel>()
    private val descriptions = ConcurrentHashMap<String, ModuleDescription>()
    private val moduleFiles = ConcurrentHashMap<String, File>()
    val moduleContexts = ConcurrentHashMap<String, ModuleContext>()
    private val enabled = ConcurrentHashMap.newKeySet<String>()
    private val recentlyLoaded = ConcurrentHashMap.newKeySet<String>()

    // ================= V2 RUNTIME =================

    /** Typed, owner/generation-aware service registry. */
    val typedServices = ModuleServiceRegistry()

    /** Explicit public-package sharing between module class loaders. */
    val sharedApis = SharedApiRegistry()

    /** Dependency graph built from descriptors (YAML + annotations). */
    val dependencyGraph = ModuleDependencyGraph()

    private val lifecycles = ConcurrentHashMap<String, ModuleLifecycle>()
    private val reloadHistory = ReloadHistory()
    private val lastResourceErrors = ConcurrentHashMap<String, String>()
    private val appliedSnapshotIds = ConcurrentHashMap<String, String>()
    private val backupStore = ModuleBackupStore(File(plugin.dataFolder, "module-backups"))

    // ================= LOADING STATE =================

    private val loading = ConcurrentHashMap.newKeySet<String>()

    // ================= LOCKS / ASYNC =================

    /**
     * One reentrant lock for every lifecycle operation. Per-module locks allowed a
     * lock-order inversion between a module and its dependents; a single lock is the
     * only ordering that is trivially deadlock-free for graph operations.
     */
    private val lifecycleMutex = ReentrantLock()
    private val lifecycleCoordinator = net.lazz.core.services.module.runtime.LifecycleOperationCoordinator()

    /** Semaphore rather than ReentrantLock: acquire/release may happen on different threads. */
    private val reloadGuard = java.util.concurrent.Semaphore(1)

    @Volatile
    private var reloadInProgress: String? = null

    /**
     * The thread currently executing a reload/update. During that window no other thread
     * may mutate lifecycle state; this prevents a main-thread command from blocking on
     * the lifecycle lock while the reload waits for the main thread (deadlock).
     */
    @Volatile
    private var reloadThread: Thread? = null

    /** Marks main-thread work that belongs to the active reload transaction. */
    private val reloadMainContext = ThreadLocal<Boolean>()

    private fun <T> callSyncReload(block: () -> T): T {
        return callSync {
            reloadMainContext.set(true)
            try {
                block()
            } finally {
                reloadMainContext.remove()
            }
        }
    }

    private fun lifecycleMutationAllowed(operation: String): Boolean {
        if (reloadMainContext.get() == true) {
            return operation.startsWith("enable(")
        }

        if (reloadInProgress != null && reloadThread == null && org.bukkit.Bukkit.isPrimaryThread()) {
            logger.warn("Ignoring $operation while reload/update '${reloadInProgress}' is starting")
            return false
        }

        val owner = reloadThread ?: return true
        if (owner === Thread.currentThread()) return true

        logger.warn(
            "Ignoring $operation while reload/update '${reloadInProgress ?: "unknown"}' is running " +
                "on thread '${owner.name}'"
        )
        return false
    }

    private val moduleExecutor = Executors.newFixedThreadPool(
        maxOf(2, minOf(4, Runtime.getRuntime().availableProcessors() / 2))
    )

    private val modulesFolder = File(plugin.dataFolder, "modules")

    @Volatile
    private var startupFuture: CompletableFuture<Void> = CompletableFuture.completedFuture(null)

    @Volatile
    private var initializing: Boolean = true

    private fun key(id: String): String = id.lowercase()

    private fun action(
        success: Boolean,
        messageKey: String,
        vararg placeholders: Pair<String, Any>,
        fallback: String = ""
    ): ModuleActionResult {
        return ModuleActionResult.localized(
            success = success,
            messageKey = messageKey,
            message = fallback,
            placeholders = placeholders
        )
    }

    private fun lifecycleOf(id: String): ModuleLifecycle =
        lifecycles.computeIfAbsent(key(id)) { ModuleLifecycle(key(id)) }

    /** Current load generation for a module (0 when never loaded). */
    fun generationOf(id: String): Long = lifecycleOf(id).generation

    fun lifecycleSnapshot(id: String): ModuleLifecycleSnapshot? =
        lifecycles[key(id)]?.snapshot()

    fun stateOf(id: String): ModuleState = lifecycleOf(id).state

    private fun <T> withLock(id: String, block: () -> T): T =
        lifecycleCoordinator.run(id, Bukkit.isPrimaryThread(), block)

    internal fun <T> runModuleCallback(
        moduleId: String? = null,
        operation: String = "callback",
        block: () -> T
    ): T {
        val diagnostics = plugin.diagnosticsOrNull()
        if (diagnostics == null || moduleId == null) {
            return lifecycleCoordinator.asCallback(block)
        }
        val version = descriptions[key(moduleId)]?.version
        val context = net.lazz.core.services.diagnostics.IncidentContext(
            sourceType = net.lazz.api.diagnostics.DiagnosticSourceType.MODULE,
            moduleId = moduleId,
            moduleVersion = version,
            operation = operation,
            category = "module-callback"
        )
        return diagnostics.withContext(context) {
            lifecycleCoordinator.asCallback(block)
        }
    }

    private fun async(block: () -> Unit): CompletableFuture<Void> {
        return CompletableFuture.runAsync(block, moduleExecutor)
    }

    private fun <T> asyncSupply(block: () -> T): CompletableFuture<T> {
        return CompletableFuture.supplyAsync(block, moduleExecutor)
    }

    private fun <T> callSync(block: () -> T): T {
        if (Bukkit.isPrimaryThread()) {
            return block()
        }

        val future = CompletableFuture<T>()
        val operationToken = lifecycleCoordinator.capture()
        val dispatchGate = Object()
        val callbackFinished = java.util.concurrent.CountDownLatch(1)
        var callbackStarted = false

        plugin.server.scheduler.runTask(plugin, Runnable {
            synchronized(dispatchGate) {
                // A timed out task that has not started must never run later against a
                // replacement generation.
                if (future.isCancelled) return@Runnable
                callbackStarted = true
            }
            try {
                future.complete(lifecycleCoordinator.withToken(operationToken, block))
            } catch (ex: Throwable) {
                future.completeExceptionally(ex)
            } finally {
                callbackFinished.countDown()
            }
        })

        return try {
            future.get(callTimeoutMs(), TimeUnit.MILLISECONDS)
        } catch (ex: java.util.concurrent.TimeoutException) {
            val running = synchronized(dispatchGate) {
                if (callbackStarted) true else {
                    future.cancel(false)
                    false
                }
            }
            // Once a callback has started it cannot safely be interrupted on Paper's
            // main thread. Keep the generation reserved until it exits.
            if (running) {
                try {
                    callbackFinished.await()
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    ex.addSuppressed(interrupted)
                }
            }
            throw IllegalStateException(
                "Timed out after ${callTimeoutMs()}ms waiting for the Paper main thread",
                ex
            )
        } catch (ex: java.util.concurrent.ExecutionException) {
            val cause = ex.cause ?: ex
            throw if (cause is RuntimeException) cause else IllegalStateException(cause.message, cause)
        }
    }

    private fun callSyncVoid(block: () -> Unit) {
        callSync { block() }
    }

    private fun notifyMenuStateChanged() {
        SmartInventorySyncRegistry.refresh(plugin, "modules")
    }

    private fun readDescriptionFromJar(file: File): ModuleDescription? {
        val inspection = ModuleJarReader.inspect(file)

        inspection.issues.forEach { issue ->
            if (issue.blocking) {
                plugin.error("${file.name}: ${issue.message}")
            } else {
                logger.warn("${file.name}: ${issue.message}")
            }
        }

        return inspection.descriptor
    }

    private fun resolveModuleJar(id: String): File? {
        val k = key(id)

        moduleFiles[k]
            ?.takeIf { it.exists() }
            ?.let { return it }

        return modulesFolder
            .listFiles { file -> file.isFile && file.name.endsWith(".jar") }
            ?.firstOrNull { file ->
                readDescriptionFromJar(file)?.id?.let(::key) == k
            }
    }

    private fun hasKnownModule(id: String): Boolean {
        val k = key(id)
        return descriptions.containsKey(k) ||
                modules.containsKey(k) ||
                moduleFiles[k]?.exists() == true ||
                resolveModuleJar(id) != null
    }

    private fun hasKnownLoadedModule(id: String): Boolean {
        val k = key(id)
        return descriptions.containsKey(k) || modules.containsKey(k)
    }

    private fun syncGraph() {
        val nodes = descriptions.values.map { it.toGraphNode() }
        dependencyGraph.replaceAll(nodes)
    }

    private fun refreshGraph(moduleId: String) {
        val desc = descriptions[key(moduleId)] ?: return
        dependencyGraph.update(desc.toGraphNode())
    }

    private fun createModuleClassLoader(
        key: String,
        file: File,
        desc: ModuleDescription
    ): ModuleClassLoader {
        val dependencies = desc.requirements()
            .map { it.name.lowercase() }
            .filter { descriptions.containsKey(it) || modules.containsKey(it) }

        val shared = sharedApis.sharedPackagesFor(dependencies)
        val generation = lifecycleOf(key).nextGeneration()

        val loader = ModuleClassLoader(
            moduleId = desc.id,
            urls = arrayOf(file.toURI().toURL()),
            parent = plugin.javaClass.classLoader,
            ownPackages = setOf(desc.packageName),
            sharedPackages = shared
        )

        try {
            sharedApis.remove(key)
            sharedApis.declare(desc.id, generation, desc.exports, loader)
        } catch (ex: Exception) {
            runCatching { loader.close() }
            throw ex
        }

        return loader
    }

    private fun validateModuleDependencies(
        desc: ModuleDescription,
        requireEnabled: Boolean = false
    ): List<String> {
        val errors = mutableListOf<String>()

        desc.requirements().forEach { requirement ->
            val dependencyId = key(requirement.name)
            val dependency = descriptions[dependencyId] ?: modules[dependencyId]

            if (dependency == null) {
                if (requirement.required) {
                    errors += "missing required module '${requirement.name}'"
                } else {
                    logger.debug("Optional dependency not installed: ${desc.id} -> ${requirement.name}")
                }
                return@forEach
            }

            val dependencyVersion = descriptions[dependencyId]?.version
                ?: (dependency as? ModuleModel)?.let { "unknown" }
                ?: "unknown"

            when (val check = VersionCompatibility.check(requirement, dependencyVersion)) {
                VersionCheck.Compatible -> Unit
                is VersionCheck.Incompatible -> {
                    val message = "requires ${requirement.name} ${requirement.constraint}, found $dependencyVersion"
                    if (requirement.required) errors += message else logger.warn("Optional version mismatch: ${desc.id} $message")
                }
                is VersionCheck.UnknownVersion -> {
                    val message = "cannot verify version '${check.actual}' of '${requirement.name}'"
                    if (requirement.required) errors += message else logger.warn("Optional version unknown: ${desc.id} $message")
                }
            }

            if (requireEnabled && requirement.required) {
                when {
                    !modules.containsKey(dependencyId) -> errors += "'${requirement.name}' is not loaded"
                    !enabled.contains(dependencyId) -> errors += "'${requirement.name}' is not enabled"
                }
            }
        }

        return errors
    }

    /**
     * Reads @ModuleDepend / @ModuleSoftDepend / plugin dependency annotations without
     * initializing the module class. A throwaway metadata loader is used and closed
     * immediately; it is never stored.
     */
    private fun enrichDescriptionWithAnnotations(
        desc: ModuleDescription,
        file: File
    ): ModuleDescription {
        return try {
            URLClassLoader(arrayOf(file.toURI().toURL()), plugin.javaClass.classLoader).use { loader ->
                val clazz = Class.forName(desc.main, false, loader)

                val hard = buildList {
                    clazz.getAnnotation(ModuleDepend::class.java)?.value?.let { addAll(it) }
                    clazz.getAnnotation(net.lazz.core.services.module.service.annotation.Depend::class.java)
                        ?.value?.let { addAll(it) }
                    clazz.getAnnotation(net.lazz.api.module.annotation.ModuleDepend::class.java)
                        ?.value?.let { addAll(it) }
                }.map { it.trim() }.filter { it.isNotEmpty() }

                val soft = buildList {
                    clazz.getAnnotation(ModuleSoftDepend::class.java)?.value?.let { addAll(it) }
                    clazz.getAnnotation(net.lazz.core.services.module.service.annotation.SoftDepend::class.java)
                        ?.value?.let { addAll(it) }
                    clazz.getAnnotation(net.lazz.api.module.annotation.ModuleSoftDepend::class.java)
                        ?.value?.let { addAll(it) }
                }.map { it.trim() }.filter { it.isNotEmpty() }
                val pluginHard = clazz.getAnnotation(ModulePluginDepend::class.java)
                    ?.value?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty() +
                    clazz.getAnnotation(net.lazz.api.module.annotation.ModulePluginDepend::class.java)
                        ?.value?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                val pluginSoft = clazz.getAnnotation(ModuleSoftPluginDepend::class.java)
                    ?.value?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty() +
                    clazz.getAnnotation(net.lazz.api.module.annotation.ModuleSoftPluginDepend::class.java)
                        ?.value?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

                if (hard.isEmpty() && soft.isEmpty() && pluginHard.isEmpty() && pluginSoft.isEmpty()) {
                    return desc
                }

                val requirements = LinkedHashMap<String, net.lazz.core.services.module.runtime.DependencyRequirement>()
                desc.requirements().forEach { requirements[it.name.lowercase()] = it }

                hard.forEach { name ->
                    requirements.putIfAbsent(
                        name.lowercase(),
                        net.lazz.core.services.module.runtime.DependencyRequirement(
                            name,
                            net.lazz.core.services.module.runtime.VersionConstraint.ANY,
                            true
                        )
                    )
                }

                soft.forEach { name ->
                    requirements.putIfAbsent(
                        name.lowercase(),
                        net.lazz.core.services.module.runtime.DependencyRequirement(
                            name,
                            net.lazz.core.services.module.runtime.VersionConstraint.ANY,
                            false
                        )
                    )
                }

                val mergedHard = (desc.depends + hard).map { it.lowercase() }.distinct()
                val mergedSoft = (desc.softDepends + soft)
                    .map { it.lowercase() }
                    .filterNot { it in mergedHard }
                    .distinct()

                desc.copy(
                    depends = mergedHard,
                    softDepends = mergedSoft,
                    dependencies = requirements.values.toList(),
                    pluginDepends = (desc.pluginDepends + pluginHard).distinct(),
                    pluginSoftDepends = (desc.pluginSoftDepends + pluginSoft).distinct()
                )
            }
        } catch (ex: Exception) {
            logger.debug("Could not read annotations from ${desc.id}: ${ex.message}")
            desc
        }
    }

    private fun cleanupLoadState(key: String, closeLoader: Boolean = true): ModuleClassLoader? {
        modules.remove(key)
        moduleContexts.remove(key)?.let { context ->
            runCatching { context.cleanup() }.onFailure { ex ->
                logger.error("Error cleaning context for $key: ${ex.message}")
            }
        }
        containers.remove(key)

        val classLoader = classLoaders.remove(key)
        sharedApis.remove(key)
        typedServices.unregisterOwner(key)

        if (closeLoader) {
            classLoader?.let { net.lazz.core.reflection.ClassAccessor.clearCache(it) }
            runCatching { classLoader?.close() }
        }

        loading.remove(key)
        return classLoader
    }

    // ================= LIFECYCLE =================

    @OnLoad
    fun onLoad() {
        logger.info("Preparing module system...")

        ModuleAPI.init(this)

        typedServices.dependencyCheck = { consumer, owner ->
            val normalizedOwner = owner.lowercase()
            consumer.equals(owner, ignoreCase = true) ||
                dependencyGraph.dependenciesOf(consumer, transitive = true, includeOptional = true)
                    .any { it.equals(normalizedOwner, ignoreCase = true) }
        }

        createFolders()
        checkModulesFolder()

        modulesFile = fileService.getYaml("modules.yml")
        loadModulesConfig()

        startupFuture = scanModulesAsync()
    }

    @OnEnable
    fun onEnable() {
        cooldownManager = CooldownManager(this, taskService)
        cooldownManager.start()

        start()
    }

    @OnDisable
    fun onDisable() {
        shutdown()
        if (::cooldownManager.isInitialized) {
            cooldownManager.stop()
        }
    }

    // ================= START / STOP =================

    fun start() {
        logger.info("Initializing modules...")

        setupCoreFeatures()

        startupFuture
            .thenCompose {
                loadModulesAsync()
            }
            .thenCompose {
                enableAllAsync(load = true)
            }
            .thenRun {
                initializing = false
                logger.info("Module system ready")
            }
            .exceptionally { ex ->
                initializing = false
                plugin.error("Error initializing module system: ${ex.message}")
                ex.printStackTrace()
                null
            }
    }

    fun shutdown() {
        initializing = true
        callSyncVoid {
            disableAll(true)
            modules.keys.toList().forEach {
                unloadModule(it, preserveConfig = true, throwOnDisableFailure = false)
            }
        }

        runCatching {
            moduleExecutor.shutdownNow()
        }

        typedServices.clear()
        sharedApis.clear()
        reloadHistory.clear()
        ModuleServiceScanner.clear()
        UserDataProviderScanner.clear()
        UserDataProviderRegistry.clear()
        ModuleMenuButtonRegistry.clear()
        net.lazz.core.reflection.ClassAccessor.clearCache()
        ModuleAPI.reset()
    }

    // ================= BOOTSTRAP =================

    fun setupCoreFeatures() {
        val executor = ModuleCommand(this)
        plugin.getCommand("lm")?.setExecutor(executor)
        plugin.getCommand("lazz")?.setExecutor(executor)
    }

    private fun loadModulesConfig() {
        val config = modulesFile.get()

        moduleConfig.clear()

        if (!config.contains("modules")) {
            config.createSection("modules")
            modulesFile.save()
            return
        }

        val section = config.getConfigurationSection("modules") ?: return

        for (key in section.getKeys(false)) {
            val enabled = section.getBoolean("$key.enabled", false)
            moduleConfig[key.lowercase()] = enabled
        }

        logger.debug("Modules config loaded: ${moduleConfig.size} entries")
    }

    private fun saveModulesConfig() {
        val config = modulesFile.get()

        config.set("modules", null)

        moduleConfig.forEach { (id, enabled) ->
            config.set("modules.$id.enabled", enabled)
        }

        if (plugin.isEnabled) {
            modulesFile.saveAsync()
        } else {
            modulesFile.save()
        }

        logger.debug("Modules config saved (${moduleConfig.size} modules)")
    }

    private fun syncModulesConfig() {

        val currentModules = descriptions.keys.toSet()

        var changed = false

        // adiciona novos módulos
        currentModules.forEach { id ->
            if (!moduleConfig.containsKey(id)) {
                logger.debug("Novo módulo detectado: $id (default=false)")
                moduleConfig[id] = false
                changed = true
            }
        }

        // remove módulos que não existem mais
        val toRemove = moduleConfig.keys.filter { id ->
            !currentModules.contains(id)
        }

        toRemove.forEach {
            logger.debug("Removendo módulo do config (não encontrado): $it")
            moduleConfig.remove(it)
            changed = true
        }

        if (changed) {
            saveModulesConfig()
        }
    }

    // ================= FILE SYSTEM =================

    private fun createFolders() {
        if (!plugin.dataFolder.exists()) {
            plugin.dataFolder.mkdirs()
        }

        if (!modulesFolder.exists()) {
            modulesFolder.mkdirs()
        }
    }

    private fun checkModulesFolder() {
        val jars = modulesFolder.listFiles { it.name.endsWith(".jar") }

        if (jars.isNullOrEmpty()) {
            logger.info("No modules found (modules folder is empty)")
            return
        }

        logger.info("${jars.size} module(s) found")
    }

    // ================= SCAN =================

    fun scanModules() {
        val jars = modulesFolder.listFiles { it.name.endsWith(".jar") } ?: return

        logger.debug("Scanning modules...")
        val seen = mutableSetOf<String>()

        jars.forEach { file ->
            try {
                val raw = readDescriptionFromJar(file)

                if (raw == null) {
                    plugin.error("${file.name} is invalid")
                    return@forEach
                }

                val desc = enrichDescriptionWithAnnotations(raw, file)
                val k = key(desc.id)

                val previous = moduleFiles[k]
                if (previous != null && previous.absolutePath != file.absolutePath) {
                    plugin.error(
                        "Duplicate module id '${desc.id}': keeping ${previous.name}, ignoring ${file.name}"
                    )
                    return@forEach
                }

                seen += k
                descriptions[k] = desc
                moduleFiles[k] = file
                lifecycles.putIfAbsent(k, ModuleLifecycle(k, ModuleState.DISCOVERED))

                logger.debug("Detected: ${desc.id} v${desc.version}")
            } catch (ex: Exception) {
                plugin.error("Error scanning ${file.name}: ${ex.message}")
            }
        }

        // Drop metadata for jars that were removed. Never drop an active module.
        descriptions.keys
            .filter { it !in seen && !modules.containsKey(it) }
            .forEach { staleKey ->
                descriptions.remove(staleKey)
                moduleFiles.remove(staleKey)
                lifecycles.remove(staleKey)
                recentlyLoaded.remove(staleKey)
                logger.debug("Removed stale module metadata: $staleKey")
            }

        syncGraph()

        val validation = dependencyGraph.validate()
        validation.issues.forEach { issue ->
            if (issue.blocking) logger.warn(issue.message) else logger.debug(issue.message)
        }

        syncModulesConfig()
    }

    fun scanModulesAsync(): CompletableFuture<Void> {
        return async { scanModules() }
    }

    fun scanModule(id: String): Boolean {
        val file = resolveModuleJar(id)
            ?: return false.also {
                plugin.error("Jar not found for: $id")
            }

        return try {
            val raw = readDescriptionFromJar(file)
                ?: return false.also {
                    plugin.error("${file.name} is invalid")
                }

            val desc = enrichDescriptionWithAnnotations(raw, file)
            val newKey = key(desc.id)

            if (newKey != key(id)) {
                plugin.error(
                    "Jar '${file.name}' declares module '${desc.id}' but '${id}' was requested"
                )
                return false
            }

            descriptions[newKey] = desc
            moduleFiles[newKey] = file
            lifecycles.putIfAbsent(newKey, ModuleLifecycle(newKey, ModuleState.DISCOVERED))
            refreshGraph(newKey)

            logger.debug("Re-scan: ${desc.id} v${desc.version}")
            true
        } catch (ex: Exception) {
            plugin.error("Error scanning $id: ${ex.message}")
            ex.printStackTrace()
            false
        }
    }

    fun scanModuleAsync(id: String): CompletableFuture<Boolean> {
        return asyncSupply { scanModule(id) }
    }

    // ================= LOAD ORDER =================

    fun resolveLoadOrder(): List<String> {
        syncGraph()
        return dependencyGraph.topologicalOrder(descriptions.keys)
    }

    // ================= LOAD =================

    fun loadModules() {
        if (plugin.state == CoreState.STOPPING || plugin.state == CoreState.STOPPED) {
            return
        }

        var loaded = 0

        val ordered = try {
            resolveLoadOrder()
        } catch (ex: Exception) {
            plugin.error("Error resolving dependencies: ${ex.message}")
            return
        }

        ordered.forEach { id ->
            if (loadModuleInternal(id, rescan = false)) {
                loaded++
            }
        }

        logger.info("$loaded module(s) loaded (ordered by dependency)")
    }

    /**
     * Loads a module without enabling it. Returns true only when the module is present in
     * [modules] at the end. The lifecycle state is the source of truth for diagnostics.
     */
    private fun loadModuleInternal(id: String, rescan: Boolean): Boolean {
        val key = key(id)

        if (modules.containsKey(key)) return true
        if (rescan && !scanModule(id)) return false

        val raw = descriptions[key] ?: return false
        val file = moduleFiles[key] ?: return false
        val desc = enrichDescriptionWithAnnotations(raw, file)
        descriptions[key] = desc
        refreshGraph(key)

        val lifecycle = lifecycleOf(key)
        val startedAt = System.currentTimeMillis()

        if (!lifecycle.tryTransition(ModuleState.VALIDATING, "load requested")) {
            lifecycle.fail("Cannot load from state ${lifecycle.state}")
            return false
        }

        if (!validatePluginDepends(desc.id, desc.pluginDepends, desc.pluginSoftDepends)) {
            lifecycle.fail("Required plugins are missing or disabled")
            logger.error("Skipping module ${desc.id} due plugin dependencies")
            return false
        }

        val dependencyErrors = validateModuleDependencies(desc, requireEnabled = false).toMutableList()

        desc.requirements().filter { it.required }.forEach { requirement ->
            if (!modules.containsKey(key(requirement.name))) {
                dependencyErrors += "'${requirement.name}' is not loaded"
            }
        }

        if (dependencyErrors.isNotEmpty()) {
            val reason = "Invalid dependencies: ${dependencyErrors.joinToString(", ")}"
            lifecycle.fail(reason)
            plugin.error("Module ${desc.id} will NOT be loaded. $reason")
            return false
        }

        var classLoader: ModuleClassLoader? = null

        try {
            logger.debug("Loading: ${desc.id}")

            lifecycle.transition(ModuleState.LOADING, "opening class loader")
            extractModuleResources(key, file)

            classLoader = createModuleClassLoader(key, file, desc)
            classLoaders[key] = classLoader

            val clazz = Class.forName(desc.main, true, classLoader)

            val container = ModuleServiceContainer(plugin.services, this, key)
            val apiContext = ModuleContext(plugin, key)
            container.context = apiContext
            containers[key] = container

            val instance = ModuleDependencyInjector.create(
                clazz as Class<Any>,
                container,
                null
            )

            val module: ModuleModel = when (instance) {
                is ModuleModel -> instance
                is net.lazz.api.module.Module -> net.lazz.core.api.ApiModuleBridge(instance, apiContext)
                else -> throw IllegalStateException(
                    "Module class ${clazz.name} does not implement ModuleModel or net.lazz.api.module.Module"
                )
            }

            val context = when (module) {
                is AbstractModule -> module.context
                is net.lazz.core.api.ApiModuleBridge -> module.context
                else -> apiContext
            }

            moduleContexts[key] = context
            modules[key] = module

            callSyncVoid { runModuleCallback(desc.id, "onLoad") { module.onLoad() } }

            lifecycle.markLoadTime(System.currentTimeMillis() - startedAt)
            lifecycle.transition(ModuleState.LOADED, "onLoad completed")
            plugin.diagnosticsOrNull()?.onModuleLifecycle(desc.id, desc.version, "LOADED")

            logger.debug("Loaded: ${desc.id} v${desc.version} (generation ${lifecycle.generation})")
            return true

        } catch (ex: Exception) {
            val reason = "${ex.javaClass.simpleName}: ${ex.message ?: "no message"}"
            plugin.error("Error loading ${desc.id}: $reason")
            ex.printStackTrace()
            plugin.captureDiagnostic(
                severity = net.lazz.api.diagnostics.DiagnosticSeverity.CRITICAL,
                message = "Module load failed",
                throwable = ex,
                moduleId = desc.id,
                operation = "load",
                category = "module-load"
            )
            plugin.diagnosticsOrNull()?.onModuleLifecycle(desc.id, desc.version, "FAILED")
            cleanupLoadState(key)
            lifecycle.fail(reason)
            return false
        }
    }

    fun loadModulesAsync(): CompletableFuture<Void> {
        return async { loadModules() }
    }

    fun loadModule(id: String): ModuleActionResult {
        if (initializing) {
            return action(
                false,
                "module.actions.already_processing",
                "module" to id,
                "reason" to "module system is still initializing"
            )
        }
        if (!lifecycleMutationAllowed("load($id)")) {
            return action(false, "module.actions.already_processing", "module" to id)
        }
        val key = key(id)

        return withLock(key) {
            try {
                if (resolveModuleJar(id) == null) {
                    return@withLock action(false, "module.actions.not_found", "module" to id)
                }

                if (modules.containsKey(key)) {
                    unloadModule(id)
                }

                if (!loadModuleInternal(id, rescan = true)) {
                    val snapshot = lifecycleOf(key).snapshot()
                    return@withLock action(
                        false,
                        "module.actions.load_error",
                        "module" to id,
                        "reason" to (snapshot.lastError ?: "load failed")
                    )
                }

                val desc = descriptions[key]
                action(true, "module.actions.load_success", "module" to (desc?.id ?: id))
            } finally {
                notifyMenuStateChanged()
            }
        }
    }

    fun loadModuleAsync(id: String): CompletableFuture<ModuleActionResult> {
        return asyncSupply { loadModule(id) }
    }

    fun loadNewModules(): ModuleLoadResult {
        if (initializing || !lifecycleMutationAllowed("loadNewModules")) {
            return ModuleLoadResult(loaded = 0, errors = 1, found = 0)
        }

        val jars = modulesFolder.listFiles { it.name.endsWith(".jar") }
            ?: return ModuleLoadResult(0, 0, 0)

        logger.debug("Checking for new modules...")

        var loaded = 0
        var errors = 0
        val found = jars.size
        val discovered = mutableListOf<String>()

        jars.forEach { file ->
            try {
                val raw = readDescriptionFromJar(file) ?: return@forEach
                val desc = enrichDescriptionWithAnnotations(raw, file)
                val id = key(desc.id)

                if (modules.containsKey(id) || descriptions.containsKey(id)) {
                    return@forEach
                }

                logger.debug("New module detected: $id")

                descriptions[id] = desc
                moduleFiles[id] = file
                lifecycles.putIfAbsent(id, ModuleLifecycle(id, ModuleState.DISCOVERED))
                discovered += id

            } catch (ex: Exception) {
                errors++
                plugin.error("Error scanning ${file.name}: ${ex.message}")
            }
        }

        syncGraph()

        // Load new modules in dependency order, not filesystem order.
        val order = runCatching {
            dependencyGraph.topologicalOrder(discovered.map(::key).toSet())
        }.getOrElse { ex ->
            logger.error("Error ordering new modules: ${ex.message}")
            discovered
        }

        order.forEach { id ->
            try {
                val result = loadModule(id)

                if (result.success && modules.containsKey(id)) {
                    recentlyLoaded.add(id)
                    loaded++
                } else {
                    errors++
                }
            } catch (ex: Exception) {
                errors++
                plugin.error("Error loading $id: ${ex.message}")
            }
        }

        syncModulesConfig()

        logger.info("$loaded module(s) loaded, $errors error(s)")
        notifyMenuStateChanged()

        return ModuleLoadResult(
            loaded = loaded,
            errors = errors,
            found = found
        )
    }

    fun loadNewModulesAsync(): CompletableFuture<ModuleLoadResult> {
        return asyncSupply { loadNewModules() }
    }

    private fun validatePluginDepends(
        moduleId: String,
        hardDepends: List<String>,
        softDepends: List<String>
    ): Boolean {

        val pluginManager = Bukkit.getPluginManager()

        val missing = mutableListOf<String>()

        // ================= HARD DEPENDS =================
        for (raw in hardDepends) {

            val pluginName = raw.trim()

            if (pluginName.isEmpty()) continue

            val plugin = pluginManager.plugins.firstOrNull {
                it.name.equals(pluginName, ignoreCase = true)
            }

            when {
                plugin == null -> missing.add("$pluginName (not installed)")
                !plugin.isEnabled -> missing.add("$pluginName (disabled)")
            }
        }

        if (missing.isNotEmpty()) {
            logger.error(
                "Module '$moduleId' blocked. Missing required plugins: ${missing.joinToString(", ")}"
            )
            return false
        }

        // ================= SOFT DEPENDS =================
        for (raw in softDepends) {

            val pluginName = raw.trim()

            if (pluginName.isEmpty()) continue

            val plugin = pluginManager.plugins.firstOrNull {
                it.name.equals(pluginName, ignoreCase = true)
            }

            if (plugin == null || !plugin.isEnabled) {
                logger.debug("Soft depend missing: $moduleId -> $pluginName")
            }
        }

        return true
    }

    // ================= EXTRACT RESOURCES =================

    private fun extractModuleResources(id: String, jarFile: File) {
        JarFile(jarFile).use { jar ->
            val prefix = "$id/"

            val hasResources = jar.entries().asSequence().any { entry ->
                !entry.isDirectory && entry.name.startsWith(prefix)
            }

            if (!hasResources) {
                logger.debug("Module $id has no resources to extract")
                return
            }

            val moduleFolder = File(modulesFolder, id).canonicalFile

            if (!moduleFolder.exists()) {
                moduleFolder.mkdirs()
            }

            val maxBytes = runCatching {
                plugin.getCoreConfig().getLong("module-resource-max-bytes", 64L * 1024 * 1024)
            }.getOrDefault(64L * 1024 * 1024)
            var extractedBytes = 0L

            jar.entries().asSequence().forEach { entry ->
                val name = entry.name

                if (!name.startsWith(prefix)) return@forEach

                val relative = name.removePrefix(prefix)
                if (relative.isBlank()) return@forEach

                val outFile = net.lazz.core.services.module.runtime.ModulePathSafety
                    .resolve(moduleFolder, relative)
                    ?: run {
                        plugin.error("Path traversal attempt in module $id: $name")
                        return@forEach
                    }

                if (entry.isDirectory) {
                    outFile.mkdirs()
                    return@forEach
                }

                if (outFile.exists()) return@forEach

                if (entry.size > 0 && extractedBytes + entry.size > maxBytes) {
                    throw IllegalStateException(
                        "Module $id resource extraction exceeds ${maxBytes} bytes; possible zip bomb"
                    )
                }

                outFile.parentFile.mkdirs()

                try {
                    jar.getInputStream(entry).use { input ->
                        outFile.outputStream().use { output ->
                            val buffer = ByteArray(8192)
                            var copied = 0L

                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break

                                copied += read
                                if (extractedBytes + copied > maxBytes) {
                                    throw IllegalStateException(
                                        "Module $id resource extraction exceeds $maxBytes bytes; possible zip bomb"
                                    )
                                }

                                output.write(buffer, 0, read)
                            }
                        }
                    }
                } catch (ex: Exception) {
                    runCatching { outFile.delete() }
                    throw ex
                }

                extractedBytes += outFile.length()

                logger.debug("Extracted: $name -> ${outFile.path}")
            }
        }
    }

    // ================= ENABLE =================

    fun enable(id: String, silent: Boolean = false, force: Boolean = false, load: Boolean = false) {
        if (!lifecycleMutationAllowed("enable($id)")) return
        val key = key(id)

        withLock(key) {
            if (!force && loading.contains(key)) return@withLock
            if (enabled.contains(key)) return@withLock

            val module = modules[key] ?: return@withLock plugin.error("Not found: $id")
            val desc = descriptions[key] ?: return@withLock
            val context = (module as? AbstractModule)?.context
                ?: moduleContexts[key]
                ?: throw IllegalStateException("Missing context")
            val lifecycle = lifecycleOf(key)

            if (!lifecycle.tryTransition(ModuleState.ENABLING, "enable requested")) {
                plugin.error("Module $id cannot be enabled from state ${lifecycle.state}")
                return@withLock
            }

            context.prepareForEnable()
            loading.add(key)
            notifyMenuStateChanged()

            var success = false
            var moduleEnableStarted = false
            val appliedProviders = mutableListOf<Pair<KClass<*>, UserDataProvider<*>>>()

            try {

                // ================= SOFT DEPENDS =================
                desc.requirements().filterNot { it.required }.forEach { requirement ->
                    val depKey = key(requirement.name)
                    val available = modules.containsKey(depKey) && enabled.contains(depKey)
                    if (!available) {
                        logger.debug("Missing optional dependency: ${desc.id} -> ${requirement.name}")
                    }
                }

                // ================= HARD DEPENDS (ids + versions) =================

                val missing = validateModuleDependencies(desc, requireEnabled = true)

                if (missing.isNotEmpty()) {
                    val reason = "Invalid dependencies: ${missing.joinToString(", ")}"
                    logger.error("Module ${desc.id} will NOT be enabled. $reason")
                    lifecycle.fail(reason)
                    return@withLock
                }

                val file = moduleFiles[key]
                    ?: throw IllegalStateException("Module file not found")

                val classLoader = classLoaders[key]
                    ?: throw IllegalStateException("ClassLoader not found for ${desc.id}")

                val container = containers[key]
                    ?: throw IllegalStateException("Container not found for $id")

                // ================= SERVICES =================

                ModuleServiceScanner.registerServices(
                    plugin,
                    file,
                    desc.packageName,
                    container,
                    classLoader,
                    module
                )

                // ================= USER DATA =================

                val providers = UserDataProviderScanner.scanAndReturn(
                    plugin,
                    file,
                    desc.packageName,
                    container,
                    classLoader,
                    module
                )

                providers.forEach { (type, provider) ->
                    runCatching {
                        userService.applyProviderToAll(type, provider, UserDataProviderRegistry.getId(provider))
                            .get(providerApplyTimeoutMs(), TimeUnit.MILLISECONDS)
                    }.onFailure { ex ->
                        logger.error("Timeout/error applying provider ${type.simpleName} for $id: ${ex.message}")
                    }
                    appliedProviders += type to provider
                }

                // ================= ENABLE SERVICES =================

                callSyncVoid {
                    context.namedServices.values.forEach { service ->
                        if (service is ModuleService) {
                            runModuleCallback(desc.id, "service-onEnable") { service.onEnable() }
                        }
                    }
                }

                // ================= MODULE ENABLE =================

                moduleEnableStarted = true
                callSyncVoid { runModuleCallback(desc.id, "onEnable") { module.onEnable() } }

                // ================= LANGUAGE =================

                try {
                    languageService.reloadModule(id)
                    logger.debug("Languages loaded for module: $id")
                } catch (ex: Exception) {
                    plugin.error("Error loading language for module $id: ${ex.message}")
                }

                success = true
                lifecycle.clearError()
                plugin.diagnosticsOrNull()?.onModuleLifecycle(desc.id, desc.version, "ENABLED")
                lifecycle.transition(ModuleState.ENABLED, "onEnable completed")

                if (!silent) {
                    callSyncVoid {
                        logger.info("Enabled: ${desc.id}")
                    }
                }

            } catch (ex: Exception) {
                val reason = "${ex.javaClass.simpleName}: ${ex.message ?: "no message"}"
                plugin.error("Error enabling ${desc.id}: $reason")
                ex.printStackTrace()
                plugin.captureDiagnostic(
                    severity = net.lazz.api.diagnostics.DiagnosticSeverity.ERROR,
                    message = "Module enable failed",
                    throwable = ex,
                    moduleId = desc.id,
                    operation = "enable",
                    category = "module-enable"
                )
                plugin.diagnosticsOrNull()?.onModuleLifecycle(desc.id, desc.version, "FAILED")
                lifecycle.fail(reason)
            } finally {
                if (success) {
                    enabled.add(key)

                    if (!load) {
                        moduleConfig[key] = true
                        saveModulesConfig()
                    }
                } else {
                    rollbackEnableFailure(key, id, module, context, appliedProviders, moduleEnableStarted)
                    enabled.remove(key)
                    typedServices.unregisterOwner(key)
                    if (lifecycle.state != ModuleState.FAILED) {
                        lifecycle.fail("Enable failed")
                    }
                }

                loading.remove(key)
                refreshOnlineCommandTree()
                notifyMenuStateChanged()
            }
        }
    }

    private fun providerApplyTimeoutMs(): Long {
        return runCatching {
            plugin.getCoreConfig().getLong("module-provider-timeout-ms", 30_000L)
        }.getOrDefault(30_000L)
    }

    private fun reloadTimeoutMs(): Long {
        return runCatching {
            plugin.getCoreConfig().getLong("module-reload-timeout-ms", 15_000L)
        }.getOrDefault(15_000L)
    }

    private fun callTimeoutMs(): Long {
        return runCatching {
            plugin.getCoreConfig().getLong("module-main-thread-timeout-ms", 30_000L)
        }.getOrDefault(30_000L)
    }

    private fun disableModuleRuntime(module: ModuleModel) {
        callSyncVoid {
            try {
                runModuleCallback(module.id, "onDisable") { module.onDisable() }
            } finally {
                (module as? AbstractModule)?.disableRuntime()
            }
        }
    }

    private fun unloadModuleRuntime(module: ModuleModel) {
        callSyncVoid {
            (module as? AbstractModule)?.unloadRuntime()
        }
    }

    private fun clearModuleCaches(id: String, saveModuleFiles: Boolean) {
        callSyncVoid {
            languageService.unloadModule(id)
            if (saveModuleFiles) {
                fileService.unloadFolderSafe("modules/$id")
            } else {
                fileService.unloadFolderNoSave("modules/$id")
            }
        }
    }

    private fun refreshOnlineCommandTree() {
        if (!plugin.isEnabled || plugin.state == CoreState.STOPPING || plugin.state == CoreState.STOPPED) {
            return
        }

        callSyncVoid {
            if (!plugin.isEnabled || plugin.state == CoreState.STOPPING || plugin.state == CoreState.STOPPED) {
                return@callSyncVoid
            }

            refreshOnlineCommandTreeNow()

            plugin.server.scheduler.runTaskLater(plugin, Runnable {
                if (!plugin.isEnabled || plugin.state == CoreState.STOPPING || plugin.state == CoreState.STOPPED) {
                    return@Runnable
                }

                refreshOnlineCommandTreeNow()
            }, 1L)
        }
    }

    private fun refreshOnlineCommandTreeNow() {
        Bukkit.getOnlinePlayers().forEach { player ->
            runCatching {
                player.updateCommands()
            }.onFailure { ex ->
                logger.debug("Error updating commands for ${player.name}: ${ex.message}")
            }
        }
    }

    private fun rollbackEnableFailure(
        key: String,
        moduleId: String,
        module: ModuleModel,
        context: ModuleContext,
        appliedProviders: List<Pair<KClass<*>, UserDataProvider<*>>>,
        moduleEnableStarted: Boolean
    ) {
        appliedProviders.forEach { (type, provider) ->
            runCatching {
                userService.removeProviderFromAll(type, provider, UserDataProviderRegistry.getId(provider)).join()
            }.onFailure { ex ->
                logger.error("Error rolling back provider ${type.simpleName} from $moduleId: ${ex.message}")
            }
        }

        runCatching {
            UserDataProviderRegistry.unregisterAll(key).join()
        }.onFailure { ex ->
            logger.error("Error unregistering providers for $moduleId: ${ex.message}")
        }

        UserDataProviderScanner.unregisterModule(key)
        ModuleAPI.unregisterAll(key)
        ModuleServiceScanner.unregisterModule(key)
        unregisterMenuButtons(key)
        context.namedServices.clear()
        typedServices.unregisterOwner(key)

        if (moduleEnableStarted) {
            runCatching {
                disableModuleRuntime(module)
            }.onFailure { ex ->
                logger.error("Error rolling back module $moduleId: ${ex.message}")
            }
        }

        runCatching {
            unloadModuleRuntime(module)
        }.onFailure { ex ->
            logger.error("Error unloading runtime of $moduleId after failed enable: ${ex.message}")
        }

        runCatching {
            callSyncVoid { context.cleanup() }
        }.onFailure { ex ->
            logger.error("Error cleaning context of $moduleId after failed enable: ${ex.message}")
        }
    }

    fun enableAll(load: Boolean = false) {
        if (plugin.state == CoreState.STOPPING || plugin.state == CoreState.STOPPED) {
            return
        }

        val ordered = try {
            resolveLoadOrder()
        } catch (ex: Exception) {
            plugin.error("Error resolving dependencies for enable.: ${ex.message}")
            return
        }

        ordered.forEach { id ->
            val k = key(id)

            val shouldEnable = moduleConfig[k] ?: false

            if (shouldEnable) {
                if (modules.containsKey(k)) {
                    enable(id, load = load)
                } else {
                    logger.debug("Module $id is configured enabled but failed to load; skipping enable")
                }
            } else {
                logger.debug("Module $id is disabled in modules.yml")
            }
        }
    }

    fun enableAllAsync(load: Boolean = false): CompletableFuture<Void> {
        return async { enableAll(load) }
    }

    fun enableAsync(id: String): CompletableFuture<ModuleActionResult> {
        val future = CompletableFuture<ModuleActionResult>()
        val key = key(id)

        if (initializing) {
            future.complete(
                action(
                    false,
                    "module.actions.already_processing",
                    "module" to id,
                    "reason" to "module system is still initializing"
                )
            )
            return future
        }

        if (!lifecycleMutationAllowed("enableAsync($id)")) {
            future.complete(action(false, "module.actions.already_processing", "module" to id))
            return future
        }

        if (!hasKnownModule(id)) {
            future.complete(action(false, "module.actions.not_found", "module" to id))
            return future
        }

        if (loading.contains(key)) {
            future.complete(action(false, "module.actions.already_processing", "module" to id))
            return future
        }

        if (enabled.contains(key)) {
            future.complete(action(false, "module.actions.already_enabled", "module" to id))
            return future
        }

        val module = modules[key]
            ?: return future.also {
                it.complete(action(false, "module.actions.not_found", "module" to id))
            }

        val desc = descriptions[key]
            ?: return future.also {
                it.complete(action(false, "module.actions.description_not_found", "module" to id))
        }

        loading.add(key)
        notifyMenuStateChanged()

        async {
            try {
                val missing = mutableListOf<String>()

                for (dep in desc.depends) {
                    val depKey = key(dep)

                    when {
                        !modules.containsKey(depKey) -> missing.add("$dep (não encontrado)")
                        !enabled.contains(depKey) -> missing.add("$dep (não ativado)")
                    }
                }

                if (missing.isNotEmpty()) {
                    future.complete(
                        action(
                            false,
                            "module.actions.invalid_dependencies",
                            "module" to id,
                            "items" to missing.joinToString("\n") { "&7- $it" }
                        )
                    )
                    return@async
                }

                enable(id, silent = true, force = true)

                future.complete(action(true, "module.actions.enable_success", "module" to id))
            } catch (ex: Exception) {
                future.complete(
                    action(
                        false,
                        "module.actions.enable_error",
                        "module" to id,
                        "reason" to (ex.message ?: "internal error")
                    )
                )
            } finally {
                loading.remove(key)
                notifyMenuStateChanged()
            }
        }

        return future
    }

    // ================= DISABLE =================

    fun disable(
        id: String,
        silent: Boolean = false,
        force: Boolean = false,
        shutdown: Boolean = false,
        saveModuleFiles: Boolean = true
    ) {
        if (!lifecycleMutationAllowed("disable($id)")) return
        val key = key(id)

        withLock(key) {

            if (!force && loading.contains(key)) return@withLock
            if (!enabled.contains(key)) return@withLock

            // Quiesce the full active dependent set before disabling any member. A
            // timeout must leave the current generation and its consumers untouched.
            val quiesceOwners = (getAllDependents(key).filter { enabled.contains(it) } + key).toSet()
            val quiesce = typedServices.quiesce(quiesceOwners, reloadTimeoutMs())
            if (!quiesce.success) {
                typedServices.resume(quiesceOwners)
                val reason = "Disable of $id aborted: ${quiesce.remaining.sumOf { it.second }} " +
                    "active lease(s) remain after ${quiesce.waitedMs}ms " +
                    quiesce.remaining.joinToString(", ") { "${it.first}=${it.second}" }
                logger.warn(reason)
                throw IllegalStateException(reason)
            }

            val lifecycle = lifecycleOf(key)
            loading.add(key)
            notifyMenuStateChanged()

            var success = false

            try {

                val dependents = getAllDependents(key)
                    .filter { enabled.contains(it) }
                    .distinct()

                dependents.forEach {
                    disable(
                        it,
                        silent = true,
                        force = true,
                        shutdown = shutdown,
                        saveModuleFiles = saveModuleFiles
                    )
                }

                val module = modules[key] ?: return@withLock
                val context = moduleContexts[key]

                lifecycle.tryTransition(ModuleState.QUIESCING, "disable requested")

                lifecycle.tryTransition(ModuleState.DISABLING, "services quiesced")

                // ================= PROVIDERS =================
                val providers = UserDataProviderRegistry.getByModule(key)

                providers.forEach { (type, provider) ->
                    runCatching {
                        userService.removeProviderFromAll(type, provider, UserDataProviderRegistry.getId(provider))
                            .get(providerApplyTimeoutMs(), TimeUnit.MILLISECONDS)
                    }.onFailure { ex ->
                        logger.error("Error removing provider ${type.simpleName} from $id: ${ex.message}")
                    }
                }

                runCatching {
                    UserDataProviderRegistry.unregisterAll(key)
                        .get(providerApplyTimeoutMs(), TimeUnit.MILLISECONDS)
                }.onFailure { ex ->
                    logger.error("Error unregistering providers for $id: ${ex.message}")
                }

                UserDataProviderScanner.unregisterModule(key)

                // ================= MODULE =================
                disableModuleRuntime(module)

                // ================= API =================
                ModuleAPI.unregisterAll(key)
                ModuleServiceScanner.unregisterModule(key)

                // ================= MENUS =================
                unregisterMenuButtons(key)

                // ================= FILE + LANG =================
                clearModuleCaches(id, saveModuleFiles)

                // ================= SERVICES / RESOURCES =================
                callSyncVoid {
                    context?.cleanup()
                }

                success = true
                lifecycle.transition(ModuleState.DISABLED, "disabled")
                lastResourceErrors.remove(key)
                plugin.diagnosticsOrNull()?.onModuleLifecycle(id, descriptions[key]?.version, "DISABLED")

                if (!silent) logger.info("Disabled: $id")

            } catch (ex: Exception) {
                val reason = "${ex.javaClass.simpleName}: ${ex.message ?: "no message"}"
                logger.error("Error disabling $id: $reason")
                ex.printStackTrace()
                plugin.captureDiagnostic(
                    severity = net.lazz.api.diagnostics.DiagnosticSeverity.ERROR,
                    message = "Module disable failed",
                    throwable = ex,
                    moduleId = id,
                    operation = "disable",
                    category = "module-disable"
                )
                lifecycle.fail(reason)
            } finally {
                enabled.remove(key)
                loading.remove(key)

                if (!shutdown) {
                    moduleConfig[key] = false
                    saveModulesConfig()
                }

                if (!success && lifecycle.state == ModuleState.DISABLING) {
                    lifecycle.fail("Disable failed")
                }

                refreshOnlineCommandTree()
                notifyMenuStateChanged()
            }
        }
    }

    fun disableAll(shutdown: Boolean = false) = withLock("shutdown") {
        enabled.toList().reversed().forEach { disable(it, shutdown = shutdown) }
    }

    fun disableAllAsync(): CompletableFuture<Void> {
        return async { callSyncVoid { disableAll() } }
    }

    fun disableAsync(id: String): CompletableFuture<ModuleActionResult> {
        val future = CompletableFuture<ModuleActionResult>()
        val key = key(id)

        if (initializing) {
            future.complete(
                action(
                    false,
                    "module.actions.already_processing",
                    "module" to id,
                    "reason" to "module system is still initializing"
                )
            )
            return future
        }

        if (!lifecycleMutationAllowed("disableAsync($id)")) {
            future.complete(action(false, "module.actions.already_processing", "module" to id))
            return future
        }

        if (loading.contains(key)) {
            future.complete(action(false, "module.actions.already_processing", "module" to id))
            return future
        }

        if (!enabled.contains(key)) {
            future.complete(action(false, "module.actions.already_disabled", "module" to id))
            return future
        }

        async {
            try {
                val dependents = getAllDependents(key).filter { enabled.contains(it) }.distinct()

                disable(id, silent = true, force = true)

                future.complete(
                    action(
                        true,
                        "module.actions.disable_success",
                        "module" to id,
                        "dependents" to if (dependents.isEmpty()) {
                            ""
                        } else {
                            "\n&cTambem desativado:\n" + dependents.joinToString("\n") { "&7- &f$it" }
                        }
                    )
                )
            } catch (ex: Exception) {
                future.complete(
                    action(
                        false,
                        "module.actions.disable_error",
                        "module" to id,
                        "reason" to (ex.message ?: "internal error")
                    )
                )
            }
        }

        return future
    }

    fun disableWithDependents(moduleId: String) {

        val dependents = getDependents(moduleId)

        dependents.forEach {
            disableWithDependents(it)
        }

        if (isEnabled(moduleId)) {
            logger.debug("Disabling module: $moduleId")
            disable(moduleId)
        }
    }

    // ================= UNLOAD =================

    fun unloadModule(
        id: String,
        preserveConfig: Boolean = false,
        throwOnDisableFailure: Boolean = true
    ) {
        if (!lifecycleMutationAllowed("unload($id)")) return
        val key = key(id)

        // unloadModule is recursive and called for every root during shutdown; once a
        // module is already UNLOADED, do not log or write config again.
        if (!modules.containsKey(key) && lifecycleOf(key).state == ModuleState.UNLOADED) {
            return
        }

        var disableFailure: String? = null

        withLock(key) {
            try {
                val dependents = dependencyGraph
                    .transitiveDependents(key)
                    .filter { modules.containsKey(key(it)) }
                    .ifEmpty { getAllDependents(key).filter { modules.containsKey(it) } }

                dependents.forEach {
                    unloadModule(
                        it,
                        preserveConfig = true,
                        throwOnDisableFailure = throwOnDisableFailure
                    )
                }

                val lifecycle = lifecycleOf(key)

                if (enabled.contains(key)) {
                    disable(
                        id,
                        silent = true,
                        force = true,
                        shutdown = preserveConfig,
                        saveModuleFiles = !preserveConfig
                    )

                    if (lifecycle.state == ModuleState.FAILED) {
                        disableFailure = lifecycle.snapshot().lastError ?: "onDisable failed"
                    }
                }

                lifecycle.tryTransition(ModuleState.UNLOADING, "unload requested")

                modules[key]?.let { module ->
                    runCatching {
                        unloadModuleRuntime(module)
                    }.onFailure { ex ->
                        logger.error("Error unloading runtime of $id: ${ex.message}")
                    }
                }

                runCatching {
                    moduleContexts[key]?.cleanup()
                }.onFailure { ex ->
                    logger.error("Error cleaning context of $id: ${ex.message}")
                }

                clearModuleCaches(id, saveModuleFiles = false)

                SmartInventorySyncRegistry.clearChannels("module:$id")
                SmartInventorySyncRegistry.refresh(plugin, "modules")

                val classLoader = cleanupLoadState(key, closeLoader = false)

                enabled.remove(key)
                recentlyLoaded.remove(key)

                // Keep the descriptor and jar so the module remains discoverable and
                // can be loaded again. UNLOADED is a lifecycle state, not a deletion.
                refreshGraph(key)

                if (disableFailure == null) {
                    lifecycle.transition(ModuleState.UNLOADED, "resources released")
                    lastResourceErrors.remove(key)
                } else {
                    lastResourceErrors[key] = disableFailure ?: "onDisable failed"
                    lifecycle.fail("onDisable failed; runtime unloaded: $disableFailure")
                }

                runCatching {
                    classLoader?.close()
                }.onSuccess {
                    logger.debug("ClassLoader closed: $id")
                }.onFailure { ex ->
                    logger.error("Error closing ClassLoader of $id: ${ex.message}")
                }

                if (!preserveConfig) {
                    moduleConfig[key] = false
                    saveModulesConfig()
                }

                logger.info("Unloaded: $id")
                plugin.diagnosticsOrNull()?.onModuleLifecycle(id, descriptions[key]?.version, "UNLOADED")
            } catch (ex: Exception) {
                val reason = "${ex.javaClass.simpleName}: ${ex.message ?: "no message"}"
                logger.error("Error unloading $id: $reason")
                plugin.captureDiagnostic(
                    severity = net.lazz.api.diagnostics.DiagnosticSeverity.ERROR,
                    message = "Module unload failed",
                    throwable = ex,
                    moduleId = id,
                    operation = "unload",
                    category = "module-unload"
                )
                lifecycleOf(key).fail(reason)
            } finally {
                notifyMenuStateChanged()
            }
        }

        if (disableFailure != null && throwOnDisableFailure) {
            throw IllegalStateException(
                "Module '$id' onDisable failed but its runtime was unloaded: $disableFailure"
            )
        }
    }

    fun unloadModuleAsync(id: String): CompletableFuture<ModuleActionResult> {
        return asyncSupply {
            if (initializing) {
                return@asyncSupply action(
                    false,
                    "module.actions.already_processing",
                    "module" to id,
                    "reason" to "module system is still initializing"
                )
            }
            if (!hasKnownModule(id)) {
                return@asyncSupply action(false, "module.actions.not_found", "module" to id)
            }

            unloadModule(id)
            if (modules.containsKey(key(id))) {
                action(
                    false,
                    "module.actions.unload_error",
                    "module" to id,
                    "reason" to (lifecycleSnapshot(id)?.lastError ?: "unload failed")
                )
            } else {
                action(true, "module.actions.unload_success", "module" to id)
            }
        }
    }

    // ================= RELOAD =================

    private data class ReloadPreparation(
        val target: String,
        val strategy: ReloadStrategy,
        val plan: ReloadPlan,
        val loadedBefore: Map<String, Boolean>,
        val enabledBefore: Map<String, Boolean>,
        val backups: Map<String, ModuleBackup>,
        val snapshots: Map<String, ModuleStateSnapshot>,
        val apiSnapshots: Map<String, net.lazz.api.module.state.ModuleStateSnapshot> = emptyMap(),
        val statePolicies: Map<String, net.lazz.api.module.state.ModuleStatePolicy> = emptyMap()
    )

    private data class ReloadExecution(
        val success: Boolean,
        val outcome: ReloadOutcome,
        val error: String?,
        val rollbackError: String?,
        val durationMs: Long
    )

    fun buildReloadPlan(id: String, strategy: ReloadStrategy = ReloadStrategy.SAFE): ReloadPlan {
        val locked = lifecycleMutex.tryLock()

        try {
            if (locked) {
                scanModule(id)
            }
            syncGraph()
            val active = (enabled + modules.keys).map { it.lowercase() }.toSet()
            return dependencyGraph.planReload(id, strategy, active)
        } finally {
            if (locked) lifecycleMutex.unlock()
        }
    }

    fun reloadAsync(
        id: String,
        strategy: ReloadStrategy = ReloadStrategy.SAFE
    ): CompletableFuture<ModuleActionResult> {
        val future = CompletableFuture<ModuleActionResult>()
        val key = key(id)

        if (initializing) {
            future.complete(
                action(
                    false,
                    "module.actions.already_processing",
                    "module" to id,
                    "reason" to "module system is still initializing"
                )
            )
            return future
        }

        if (loading.contains(key)) {
            future.complete(action(false, "module.actions.already_processing", "module" to id))
            return future
        }

        if (!hasKnownModule(id)) {
            future.complete(action(false, "module.actions.not_found", "module" to id))
            return future
        }

        if (lifecycleOf(key).state == ModuleState.FAILED && !modules.containsKey(key)) {
            val reason = "Module is FAILED and has no loaded runtime; unload to reset the failed state, then load it (or update its jar before loading)"
            val rejectedAt = System.currentTimeMillis()
            recordReload(
                target = id,
                strategy = strategy,
                affected = listOf(id),
                outcome = ReloadOutcome.REJECTED,
                startedAt = rejectedAt,
                durationMs = 0,
                error = reason
            )
            future.complete(
                action(
                    false,
                    "module.actions.reload_rejected",
                    "module" to id,
                    "reason" to reason
                )
            )
            return future
        }

        if (!reloadGuard.tryAcquire()) {
            future.complete(
                action(
                    false,
                    "module.actions.already_processing",
                    "module" to id,
                    "reason" to "another reload is in progress (${reloadInProgress ?: "unknown"})"
                )
            )
            return future
        }

        reloadInProgress = id

        async {
            reloadThread = Thread.currentThread()
            try {
                val preparation = prepareReload(id, strategy, emptyMap())

                if (!preparation.plan.canProceed) {
                    val reason = preparation.plan.issues.joinToString("; ") { it.message }
                    recordReload(
                        target = id,
                        strategy = strategy,
                        affected = preparation.plan.affected,
                        outcome = ReloadOutcome.REJECTED,
                        startedAt = System.currentTimeMillis(),
                        durationMs = 0,
                        error = reason
                    )

                    future.complete(
                        action(
                            false,
                            "module.actions.reload_rejected",
                            "module" to id,
                            "reason" to reason
                        )
                    )
                    return@async
                }

                val execution = executeReload(preparation)

                when (execution.outcome) {
                    ReloadOutcome.SUCCESS -> future.complete(
                        action(
                            true,
                            "module.actions.reload_success",
                            "module" to id,
                            "affected" to preparation.plan.affected.joinToString(", "),
                            "duration" to execution.durationMs
                        )
                    )

                    ReloadOutcome.ROLLED_BACK -> future.complete(
                        action(
                            false,
                            "module.actions.reload_rolled_back",
                            "module" to id,
                            "reason" to (execution.error ?: "unknown"),
                            "duration" to execution.durationMs
                        )
                    )

                    ReloadOutcome.ROLLBACK_FAILED -> future.complete(
                        action(
                            false,
                            "module.actions.reload_rollback_failed",
                            "module" to id,
                            "reason" to (execution.error ?: "unknown"),
                            "rollback" to (execution.rollbackError ?: "unknown")
                        )
                    )

                    else -> future.complete(
                        action(
                            false,
                            "module.actions.reload_error",
                            "module" to id,
                            "reason" to (execution.error ?: "reload rejected")
                        )
                    )
                }

            } catch (ex: Exception) {
                logger.error("Error reloading: $id: ${ex.message}")
                ex.printStackTrace()

                future.complete(
                    action(
                        false,
                        "module.actions.reload_error",
                        "module" to id,
                        "reason" to (ex.message ?: "internal error")
                    )
                )
            } finally {
                reloadThread = null
                reloadInProgress = null
                reloadGuard.release()
                notifyMenuStateChanged()
            }
        }

        return future
    }

    private fun prepareReload(
        id: String,
        strategy: ReloadStrategy,
        explicitBackups: Map<String, ModuleBackup>
    ): ReloadPreparation {
        val plan = withLock(key(id)) {
            scanModule(id)
            syncGraph()

            val active = (enabled + modules.keys).map { it.lowercase() }.toSet()
            dependencyGraph.planReload(id, strategy, active)
        }

        return capturePreparation(id, plan, explicitBackups)
    }

    /**
     * Captures artifacts, snapshots and the enabled/loaded state of every module in the
     * plan. Must run before any module is unloaded.
     */
    private fun capturePreparation(
        id: String,
        plan: ReloadPlan,
        explicitBackups: Map<String, ModuleBackup>
    ): ReloadPreparation {
        val captureStartedAt = System.currentTimeMillis()
        val affectedKeys = plan.affected.map(::key)

        fun strictFailure(message: String): Nothing {
            recordReload(
                target = id,
                strategy = plan.strategy,
                affected = plan.affected,
                outcome = ReloadOutcome.FAILED,
                startedAt = captureStartedAt,
                durationMs = System.currentTimeMillis() - captureStartedAt,
                error = message
            )
            throw IllegalStateException(message)
        }

        val loadedBefore = affectedKeys.associateWith { modules.containsKey(it) }
        val enabledBefore = affectedKeys.associateWith { enabled.contains(it) }

        val backups = LinkedHashMap<String, ModuleBackup>()
        explicitBackups.forEach { (moduleKey, backup) -> backups[key(moduleKey)] = backup }

        affectedKeys.forEach { affectedKey ->
            if (affectedKey in backups) return@forEach
            if (loadedBefore[affectedKey] != true) return@forEach

            val file = moduleFiles[affectedKey] ?: return@forEach
            val version = runCatching {
                ModuleJarReader.inspect(file).descriptor?.version
            }.getOrNull() ?: descriptions[affectedKey]?.version ?: "unknown"

            val backup = runCatching {
                backupStore.backup(affectedKey, version, file)
            }.getOrElse { ex ->
                throw IllegalStateException(
                    "Cannot back up module '$affectedKey' before reload; aborting to keep rollback safe: " +
                        "${ex.javaClass.simpleName}: ${ex.message}",
                    ex
                )
            }

            backups[affectedKey] = backup
        }

        val snapshots = LinkedHashMap<String, ModuleStateSnapshot>()
        val apiSnapshots = LinkedHashMap<String, net.lazz.api.module.state.ModuleStateSnapshot>()
        val statePolicies = LinkedHashMap<String, net.lazz.api.module.state.ModuleStatePolicy>()

        affectedKeys.forEach { affectedKey ->
            if (enabledBefore[affectedKey] != true) return@forEach
            val module = modules[affectedKey] ?: return@forEach

            val apiState = (module as? net.lazz.core.api.ApiModuleBridge)?.delegate
                as? net.lazz.api.module.state.StatefulModule

            if (apiState != null) {
                val policy = apiState.statePolicy
                statePolicies[affectedKey] = policy
                val snapshot = callSync {
                    runCatching { apiState.exportState() }
                        .onFailure { ex ->
                            logger.error("API state export failed for $affectedKey: ${ex.message}")
                        }
                        .getOrNull()
                }

                if (snapshot == null) {
                    if (policy == net.lazz.api.module.state.ModuleStatePolicy.STRICT) {
                        strictFailure("Strict state export failed for module '$affectedKey'")
                    }
                    return@forEach
                }

                apiSnapshots[affectedKey] = try {
                    snapshot.copy(data = SnapshotValidator.copy(snapshot.data))
                } catch (failure: Exception) {
                    if (policy == net.lazz.api.module.state.ModuleStatePolicy.STRICT) {
                        strictFailure("Strict state snapshot validation failed for '$affectedKey': ${failure.message}")
                    }
                    logger.warn("BEST_EFFORT state snapshot for '$affectedKey' was skipped: ${failure.message}")
                    return@forEach
                }
                return@forEach
            }

            val coreState = module as? StatefulModule ?: return@forEach
            val policy = coreState.statePolicy
            statePolicies[affectedKey] = policy

            val snapshot = callSync {
                runCatching { coreState.exportState() }
                    .onFailure { ex ->
                        logger.error("State export failed for $affectedKey: ${ex.message}")
                    }
                    .getOrNull()
            }

            if (snapshot == null) {
                if (policy == net.lazz.api.module.state.ModuleStatePolicy.STRICT) {
                    strictFailure("Strict state export failed for module '$affectedKey'")
                }
                return@forEach
            }

            snapshots[affectedKey] = try {
                ModuleStateSnapshot(snapshot.schemaVersion, SnapshotValidator.copy(snapshot.data), snapshot.id)
            } catch (failure: Exception) {
                if (policy == net.lazz.api.module.state.ModuleStatePolicy.STRICT) {
                    strictFailure("Strict state snapshot validation failed for '$affectedKey': ${failure.message}")
                }
                logger.warn("BEST_EFFORT state snapshot for '$affectedKey' was skipped: ${failure.message}")
                return@forEach
            }
        }

        return ReloadPreparation(
            target = id,
            strategy = plan.strategy,
            plan = plan,
            loadedBefore = loadedBefore,
            enabledBefore = enabledBefore,
            backups = backups,
            snapshots = snapshots,
            apiSnapshots = apiSnapshots,
            statePolicies = statePolicies
        )
    }

    private fun executeReload(
        preparation: ReloadPreparation,
        beforeLoad: (() -> ReloadPlan?)? = null
    ): ReloadExecution {
        // Serialized by reloadGuard + reloadThread. Do not hold lifecycleMutex across
        // callSync-to-main: enable/state restore acquire it on the main thread.
        val startedAt = System.currentTimeMillis()
        val affectedKeys = preparation.plan.affected.map(::key)
        val ownerSet = affectedKeys.toSet()

        try {
            val quiesce = typedServices.quiesce(ownerSet, reloadTimeoutMs())

            if (!quiesce.success) {
                typedServices.resume(ownerSet)
                val reason = "Quiesce timed out after ${quiesce.waitedMs}ms; " +
                    "active leases: " + quiesce.remaining.joinToString(", ") { "${it.first}=${it.second}" }

                recordReload(
                    target = preparation.target,
                    strategy = preparation.strategy,
                    affected = preparation.plan.affected,
                    outcome = ReloadOutcome.REJECTED,
                    startedAt = startedAt,
                    durationMs = System.currentTimeMillis() - startedAt,
                    error = reason
                )

                return ReloadExecution(false, ReloadOutcome.REJECTED, reason, null, System.currentTimeMillis() - startedAt)
            }

            // Batch command removal into one main-thread task. CommandAPI triggers a
            // Paper datapack reload for unregistration; one batch is much cheaper than
            // one reload per module.
            unregisterCommandsForReload(preparation.plan.unloadOrder)

            // Unload dependents first, then the target. An onDisable failure is logged
            // and recorded, but must not make a broken version impossible to update
            // away; the runtime is still unloaded and retried by the next generation.
            preparation.plan.unloadOrder.forEach { moduleId ->
                unloadModule(
                    moduleId,
                    preserveConfig = true,
                    throwOnDisableFailure = false
                )
            }

            val stillLoaded = preparation.plan.unloadOrder.filter { modules.containsKey(key(it)) }
            if (stillLoaded.isNotEmpty()) {
                throw IllegalStateException("Modules still loaded after unload: ${stillLoaded.joinToString(", ")}")
            }

            // Artifact swap happens only after the old loaders are closed. This is
            // required on Windows, where replacing an open jar can fail.
            val effectivePlan = beforeLoad?.invoke() ?: preparation.plan

            // Load dependencies before consumers.
            val restoreLoadOrder = effectivePlan.loadOrder.filter { moduleId ->
                preparation.loadedBefore[key(moduleId)] == true
            }
            restoreLoadOrder.forEach { moduleId ->
                val result = loadModule(moduleId)
                if (!result.success) {
                    throw IllegalStateException("Load failed for '$moduleId': ${result.message.ifEmpty { result.messageKey }}")
                }
            }

            // Enable the whole graph on one main-thread pass. CommandAPI schedules a
            // Paper datapack reload for registration; coalescing enables avoids one
            // reload per module.
            callSyncReload {
                restoreLoadOrder.forEach { moduleId ->
                    val moduleKey = key(moduleId)
                    if (preparation.enabledBefore[moduleKey] != true) return@forEach

                    enable(moduleId, silent = true, force = true, load = true)

                    if (!enabled.contains(moduleKey)) {
                        throw IllegalStateException("Enable failed for '$moduleId'")
                    }
                }
            }

            // Restore plain, loader-independent state after the new generation is up.
            val stateKeys = preparation.snapshots.keys + preparation.apiSnapshots.keys
            stateKeys.forEach { moduleKey ->
                applyStateSnapshot(
                    moduleKey = moduleKey,
                    coreSnapshot = preparation.snapshots[moduleKey],
                    apiSnapshot = preparation.apiSnapshots[moduleKey],
                    policy = preparation.statePolicies[moduleKey]
                        ?: net.lazz.api.module.state.ModuleStatePolicy.STRICT
                )
            }

            val missingLoaded = preparation.loadedBefore
                .filterValues { it }
                .keys
                .filter { !modules.containsKey(it) }

            val missingEnabled = preparation.enabledBefore
                .filterValues { it }
                .keys
                .filter { !enabled.contains(it) }

            if (missingLoaded.isNotEmpty() || missingEnabled.isNotEmpty()) {
                throw IllegalStateException(
                    "Post-reload verification failed: notLoaded=$missingLoaded notEnabled=$missingEnabled"
                )
            }

            val duration = System.currentTimeMillis() - startedAt

            recordReload(
                target = preparation.target,
                strategy = preparation.strategy,
                affected = effectivePlan.affected,
                outcome = ReloadOutcome.SUCCESS,
                startedAt = startedAt,
                durationMs = duration
            )
            plugin.diagnosticsOrNull()?.onModuleLifecycle(
                preparation.target,
                descriptions[key(preparation.target)]?.version,
                "ENABLED"
            )

            return ReloadExecution(true, ReloadOutcome.SUCCESS, null, null, duration)

        } catch (ex: Exception) {
            val cause = "${ex.javaClass.simpleName}: ${ex.message ?: "no message"}"
            logger.error("Reload of ${preparation.target} failed: $cause")
            ex.printStackTrace()
            plugin.captureDiagnostic(
                severity = net.lazz.api.diagnostics.DiagnosticSeverity.ERROR,
                message = "Module reload failed",
                throwable = ex,
                moduleId = preparation.target,
                operation = "reload",
                category = "module-reload"
            )

            val rollbackError = rollbackReload(preparation)
            val duration = System.currentTimeMillis() - startedAt

            val outcome = if (rollbackError == null) ReloadOutcome.ROLLED_BACK else ReloadOutcome.ROLLBACK_FAILED

            recordReload(
                target = preparation.target,
                strategy = preparation.strategy,
                affected = preparation.plan.affected,
                outcome = outcome,
                startedAt = startedAt,
                durationMs = duration,
                error = cause,
                rollbackError = rollbackError
            )

            return ReloadExecution(false, outcome, cause, rollbackError, duration)
        }
    }

    /**
     * Restores the jars captured before the reload and brings the previous generation
     * back. Returns null on success, or a description of the rollback failure.
     */
    private fun unregisterCommandsForReload(moduleIds: List<String>) {
        val drained = moduleIds.flatMap { moduleId ->
            moduleContexts[key(moduleId)]?.commandRegistry?.drainForReload().orEmpty()
        }

        if (drained.isEmpty()) return

        callSyncVoid {
            drained.forEach { (name, aliases) ->
                runCatching { CommandAPI.unregister(name, true) }
                aliases.forEach { alias -> runCatching { CommandAPI.unregister(alias) } }
            }
        }
    }

    private fun rollbackReload(preparation: ReloadPreparation): String? {
        return try {
            // Remove anything partially initialized.
            preparation.plan.unloadOrder.forEach { moduleId ->
                if (modules.containsKey(key(moduleId))) {
                    unloadModule(
                        moduleId,
                        preserveConfig = true,
                        throwOnDisableFailure = false
                    )
                }
            }

            // Restore the previous artifacts before loading them again.
            preparation.backups.forEach { (moduleKey, backup) ->
                val target = moduleFiles[moduleKey]
                    ?: File(modulesFolder, "${descriptions[moduleKey]?.id ?: moduleKey}.jar")

                backupStore.restore(backup, target)
                moduleFiles[moduleKey] = target
                scanModule(moduleKey)
            }

            syncGraph()

            val restoredActive = preparation.loadedBefore
                .filterValues { it }
                .keys
                .toSet()
            val restoredPlan = dependencyGraph.planReload(
                preparation.target,
                ReloadStrategy.SAFE,
                restoredActive
            )
            val rollbackOrder = if (restoredPlan.canProceed) {
                restoredPlan.loadOrder
            } else {
                logger.warn(
                    "Rollback graph could not be re-planned (${restoredPlan.issues.joinToString("; ") { it.message }}); " +
                        "using the pre-failure order"
                )
                preparation.plan.loadOrder
            }

            rollbackOrder.forEach { moduleId ->
                val moduleKey = key(moduleId)
                if (preparation.loadedBefore[moduleKey] != true) return@forEach

                val loaded = loadModule(moduleId)
                if (!loaded.success) {
                    throw IllegalStateException("Rollback load failed for '$moduleId'")
                }
            }

            callSyncReload {
                rollbackOrder.forEach { moduleId ->
                    val moduleKey = key(moduleId)
                    if (preparation.enabledBefore[moduleKey] != true) return@forEach

                    enable(moduleId, silent = true, force = true, load = true)
                    if (!enabled.contains(moduleKey)) {
                        throw IllegalStateException("Rollback enable failed for '$moduleId'")
                    }
                }
            }

            val stateKeys = preparation.snapshots.keys + preparation.apiSnapshots.keys
            stateKeys.forEach { moduleKey ->
                applyStateSnapshot(
                    moduleKey = moduleKey,
                    coreSnapshot = preparation.snapshots[moduleKey],
                    apiSnapshot = preparation.apiSnapshots[moduleKey],
                    policy = preparation.statePolicies[moduleKey]
                        ?: net.lazz.api.module.state.ModuleStatePolicy.STRICT
                )
            }

            val stillMissing = preparation.loadedBefore
                .filterValues { it }
                .keys
                .filter { !modules.containsKey(it) }

            if (stillMissing.isNotEmpty()) {
                throw IllegalStateException("Rollback verification failed for: ${stillMissing.joinToString(", ")}")
            }

            logger.info("Rollback completed for ${preparation.target}")
            null

        } catch (ex: Exception) {
            val reason = "${ex.javaClass.simpleName}: ${ex.message ?: "no message"}"
            logger.error("Rollback FAILED for ${preparation.target}: $reason")

            preparation.plan.affected.forEach { moduleId ->
                val moduleKey = key(moduleId)
                lifecycleOf(moduleKey).fail("Rollback failed: $reason")
                typedServices.setState(moduleKey, net.lazz.core.services.module.runtime.ServiceState.UNAVAILABLE)
            }

            reason
        }
    }

    private fun applyStateSnapshot(
        moduleKey: String,
        coreSnapshot: ModuleStateSnapshot?,
        apiSnapshot: net.lazz.api.module.state.ModuleStateSnapshot?,
        policy: net.lazz.api.module.state.ModuleStatePolicy
    ) {
        val snapshotId = coreSnapshot?.id ?: apiSnapshot?.id ?: return

        if (appliedSnapshotIds[moduleKey] == snapshotId) {
            logger.debug("State snapshot $snapshotId already applied to $moduleKey; skipping duplicate restore")
            return
        }

        try {
            when {
                coreSnapshot != null -> {
                    val module = modules[moduleKey] as? StatefulModule ?: return
                    callSync { module.restoreState(coreSnapshot) }
                }

                apiSnapshot != null -> {
                    val bridge = modules[moduleKey] as? net.lazz.core.api.ApiModuleBridge ?: return
                    val module = bridge.delegate as? net.lazz.api.module.state.StatefulModule ?: return
                    callSync { module.restoreState(apiSnapshot) }
                }
            }

            appliedSnapshotIds[moduleKey] = snapshotId
        } catch (ex: Exception) {
            val reason = "State restore failed for $moduleKey: ${ex.message}"
            if (policy == net.lazz.api.module.state.ModuleStatePolicy.STRICT) {
                throw IllegalStateException(reason, ex)
            }
            logger.error(reason)
        }
    }

    // ================= UPDATE / ROLLBACK =================

    fun findPendingJar(id: String): File? {
        val key = key(id)
        return listOf(
            File(modulesFolder, "$key.jar.pending"),
            File(modulesFolder, "$key.jar.new")
        ).firstOrNull { it.exists() }
    }

    fun updateModuleAsync(id: String, stagedJar: File? = null): CompletableFuture<ModuleActionResult> {
        if (initializing) {
            return CompletableFuture.completedFuture(
                action(
                    false,
                    "module.actions.already_processing",
                    "module" to id,
                    "reason" to "module system is still initializing"
                )
            )
        }

        if (!reloadGuard.tryAcquire()) {
            return CompletableFuture.completedFuture(
                action(
                    false,
                    "module.actions.already_processing",
                    "module" to id,
                    "reason" to "another reload/update is in progress (${reloadInProgress ?: "unknown"})"
                )
            )
        }

        reloadInProgress = "update:$id"

        return asyncSupply {
            reloadThread = Thread.currentThread()
            val key = key(id)

            if (!hasKnownModule(id)) {
                return@asyncSupply action(false, "module.actions.not_found", "module" to id)
            }

            val staged = stagedJar ?: findPendingJar(id)

            if (staged == null || !staged.exists()) {
                return@asyncSupply action(
                    false,
                    "module.actions.update_missing_artifact",
                    "module" to id,
                    "reason" to "place the new jar at modules/$key.jar.pending"
                )
            }

            val currentJar = moduleFiles[key]
                ?: return@asyncSupply action(false, "module.actions.file_not_found", "module" to id)

            if (staged.absolutePath == currentJar.absolutePath) {
                return@asyncSupply action(
                    false,
                    "module.actions.update_incompatible",
                    "module" to id,
                    "reason" to "the active jar was replaced in place; rollback cannot be guaranteed. " +
                        "Use modules/$key.jar.pending or /lazz modules rollback."
                )
            }

            val inspection = ModuleJarReader.inspect(staged, expectedId = id)
            val blocking = inspection.issues.filter { it.blocking }

            if (blocking.isNotEmpty()) {
                return@asyncSupply action(
                    false,
                    "module.actions.update_invalid_jar",
                    "module" to id,
                    "reason" to blocking.joinToString("; ") { it.message }
                )
            }

            val candidate = inspection.descriptor
                ?: return@asyncSupply action(false, "module.actions.update_invalid_jar", "module" to id)

            val validationGraph = ModuleDependencyGraph()
            dependencyGraph.all().forEach { node ->
                validationGraph.update(
                    if (node.normalizedId == key) candidate.toGraphNode() else node
                )
            }

            val active = (enabled + modules.keys).map { it.lowercase() }.toSet()
            val validation = validationGraph.validate(active)
            val candidatePlan = validationGraph.planReload(id, ReloadStrategy.SAFE, active)

            val old = descriptions[key]
            val removedExports = old?.exports.orEmpty().toSet() - candidate.exports.toSet()
            val hasDependents = validationGraph.transitiveDependents(id).isNotEmpty()

            val issues = mutableListOf<String>()
            issues += validation.blockingIssues.map { it.message }
            issues += candidatePlan.issues.filter { it.blocking }.map { it.message }

            if (hasDependents && removedExports.isNotEmpty()) {
                issues += "New version removes exported API package(s): ${removedExports.joinToString(", ")}"
            }

            if (hasDependents && old != null) {
                val comparedPackages = old.exports.intersect(candidate.exports.toSet())
                val compatibilityIssues = runCatching {
                    ApiCompatibilityChecker.check(
                        oldJar = currentJar,
                        newJar = staged,
                        exportedPackages = comparedPackages,
                        parent = plugin.javaClass.classLoader
                    )
                }.getOrElse { ex ->
                    listOf(
                        net.lazz.core.services.module.runtime.ApiCompatibilityIssue(
                            className = "<checker>",
                            member = "<checker>",
                            reason = "binary compatibility could not be verified: " +
                                "${ex.javaClass.simpleName}: ${ex.message}"
                        )
                    )
                }

                compatibilityIssues.forEach { issue ->
                    issues += "Binary API break for ${issue.className}.${issue.member}: ${issue.reason}"
                }
            }

            if (issues.isNotEmpty()) {
                return@asyncSupply action(
                    false,
                    "module.actions.update_incompatible",
                    "module" to id,
                    "reason" to issues.distinct().joinToString("; ")
                )
            }

            val oldVersion = old?.version ?: "unknown"
            if (staged.absolutePath != currentJar.absolutePath) {
                runCatching {
                    net.lazz.core.services.module.runtime.ModuleFileOps.requireAtomicReplaceSupport(currentJar)
                }.onFailure { failure ->
                    return@asyncSupply action(
                        false,
                        "module.actions.update_error",
                        "module" to id,
                        "reason" to "Atomic jar replacement is unavailable; active generation was preserved: ${failure.message}"
                    )
                }
            }
            val backup = backupStore.backup(key, oldVersion, currentJar)

            // Capture state and artifacts before unloading; the jar is swapped only
            // after the old class loaders are closed.
            val plan = withLock(key) {
                syncGraph()
                val active = (enabled + modules.keys).map { it.lowercase() }.toSet()
                dependencyGraph.planReload(id, ReloadStrategy.SAFE, active)
            }
            val preparation = capturePreparation(id, plan, mapOf(key to backup))

            if (!preparation.plan.canProceed) {
                val reason = preparation.plan.issues.joinToString("; ") { it.message }
                return@asyncSupply action(
                    false,
                    "module.actions.update_incompatible",
                    "module" to id,
                    "reason" to reason
                )
            }

            val execution = executeReload(preparation) {
                if (staged.absolutePath != currentJar.absolutePath) {
                    net.lazz.core.services.module.runtime.ModuleFileOps.replace(staged, currentJar)
                }

                if (!scanModule(id)) {
                    throw IllegalStateException("New jar for '$id' could not be re-scanned after swap")
                }

                syncGraph()

                // The active set must come from the pre-unload snapshot. At this point
                // the current maps are empty for the affected graph.
                val newActive = preparation.loadedBefore
                    .filterValues { it }
                    .keys
                    .toMutableSet()
                newActive += preparation.enabledBefore.filterValues { it }.keys
                newActive += key(id)

                val newPlan = dependencyGraph.planReload(id, ReloadStrategy.SAFE, newActive)

                if (!newPlan.canProceed) {
                    throw IllegalStateException(
                        "Post-swap plan rejected: ${newPlan.issues.joinToString("; ") { it.message }}"
                    )
                }

                newPlan
            }

            if (execution.outcome == ReloadOutcome.SUCCESS && staged.absolutePath != currentJar.absolutePath) {
                runCatching { staged.delete() }
            }

            when (execution.outcome) {
                ReloadOutcome.SUCCESS -> action(
                    true,
                    "module.actions.update_success",
                    "module" to id,
                    "version" to (descriptions[key]?.version ?: candidate.version)
                )
                ReloadOutcome.ROLLED_BACK -> action(
                    false,
                    "module.actions.update_rolled_back",
                    "module" to id,
                    "reason" to (execution.error ?: "unknown")
                )
                else -> action(
                    false,
                    "module.actions.update_error",
                    "module" to id,
                    "reason" to (execution.error ?: execution.rollbackError ?: "update failed")
                )
            }
        }.whenComplete { _, _ ->
            reloadThread = null
            reloadInProgress = null
            reloadGuard.release()
        }
    }

    fun rollbackModuleAsync(id: String): CompletableFuture<ModuleActionResult> {
        if (initializing) {
            return CompletableFuture.completedFuture(
                action(
                    false,
                    "module.actions.already_processing",
                    "module" to id,
                    "reason" to "module system is still initializing"
                )
            )
        }

        if (!reloadGuard.tryAcquire()) {
            return CompletableFuture.completedFuture(
                action(
                    false,
                    "module.actions.already_processing",
                    "module" to id,
                    "reason" to "another reload/update is in progress (${reloadInProgress ?: "unknown"})"
                )
            )
        }

        reloadInProgress = "rollback:$id"

        return asyncSupply {
            reloadThread = Thread.currentThread()
            val key = key(id)

            val currentJar = moduleFiles[key]
                ?: return@asyncSupply action(false, "module.actions.file_not_found", "module" to id)

            val backups = backupStore.list(key)
            val backup = backups.firstOrNull { candidate ->
                runCatching {
                    Files.mismatch(currentJar.toPath(), candidate.file.toPath()) != -1L
                }.getOrDefault(false)
            } ?: backups.firstOrNull()
            ?: return@asyncSupply action(false, "module.actions.rollback_not_found", "module" to id)

            val safety = runCatching {
                backupStore.backup(key, descriptions[key]?.version ?: "unknown", currentJar)
            }.getOrNull()

            runCatching {
                net.lazz.core.services.module.runtime.ModuleFileOps.requireAtomicReplaceSupport(currentJar)
            }.onFailure { failure ->
                return@asyncSupply action(
                    false,
                    "module.actions.update_error",
                    "module" to id,
                    "reason" to "Atomic jar replacement is unavailable; active generation was preserved: ${failure.message}"
                )
            }

            // Unload the current generation before touching the jar, then restore the
            // previous artifact and load it in one transactional step.
            val plan = withLock(key) {
                syncGraph()
                val active = (enabled + modules.keys).map { it.lowercase() }.toSet()
                dependencyGraph.planReload(id, ReloadStrategy.SAFE, active)
            }
            val preparation = capturePreparation(id, plan, safety?.let { mapOf(key to it) }.orEmpty())

            if (!preparation.plan.canProceed) {
                return@asyncSupply action(
                    false,
                    "module.actions.rollback_failed",
                    "module" to id,
                    "reason" to preparation.plan.issues.joinToString("; ") { it.message }
                )
            }

            val execution = executeReload(preparation) {
                backupStore.restore(backup, currentJar)

                if (!scanModule(key)) {
                    throw IllegalStateException("Restored jar for '$id' could not be re-scanned")
                }

                syncGraph()

                val restoredActive = preparation.loadedBefore
                    .filterValues { it }
                    .keys
                    .toMutableSet()
                restoredActive += preparation.enabledBefore.filterValues { it }.keys
                restoredActive += key(id)

                val restoredPlan = dependencyGraph.planReload(id, ReloadStrategy.SAFE, restoredActive)

                if (!restoredPlan.canProceed) {
                    throw IllegalStateException(
                        "Restored plan rejected: ${restoredPlan.issues.joinToString("; ") { it.message }}"
                    )
                }

                restoredPlan
            }

            if (execution.outcome == ReloadOutcome.SUCCESS) {
                action(
                    true,
                    "module.actions.rollback_success",
                    "module" to id,
                    "version" to backup.version
                )
            } else {
                action(
                    false,
                    "module.actions.rollback_failed",
                    "module" to id,
                    "reason" to (execution.error ?: execution.rollbackError ?: "rollback failed")
                )
            }
        }.whenComplete { _, _ ->
            reloadThread = null
            reloadInProgress = null
            reloadGuard.release()
        }
    }

    private fun recordReload(
        target: String,
        strategy: ReloadStrategy,
        affected: List<String>,
        outcome: ReloadOutcome,
        startedAt: Long,
        durationMs: Long,
        error: String? = null,
        rollbackError: String? = null
    ) {
        reloadHistory.record(
            ReloadRecord(
                target = target,
                strategy = strategy,
                affected = affected,
                outcome = outcome,
                startedAt = startedAt,
                durationMs = durationMs,
                error = error,
                rollbackError = rollbackError
            )
        )
    }

    fun enableCheckedAsync(id: String): CompletableFuture<ModuleActionResult> {
        val key = key(id)

        if (!hasKnownModule(id)) {
            return CompletableFuture.completedFuture(
                action(false, "module.actions.not_found", "module" to id)
            )
        }

        if (!modules.containsKey(key)) {
            return CompletableFuture.completedFuture(
                action(false, "module.actions.not_loaded", "module" to id)
            )
        }

        return enableAsync(id).thenApply { result ->
            if (result.success && !enabled.contains(key)) {
                action(false, "module.actions.enable_failed", "module" to id)
            } else {
                result
            }
        }
    }

    fun disableCheckedAsync(id: String): CompletableFuture<ModuleActionResult> {
        val key = key(id)

        if (!hasKnownLoadedModule(id)) {
            return CompletableFuture.completedFuture(
                action(false, "module.actions.not_found", "module" to id)
            )
        }

        if (!modules.containsKey(key)) {
            return CompletableFuture.completedFuture(
                action(false, "module.actions.not_loaded", "module" to id)
            )
        }

        return disableAsync(id).thenApply { result ->
            if (result.success && enabled.contains(key)) {
                action(false, "module.actions.disable_failed", "module" to id)
            } else {
                result
            }
        }
    }

    fun reloadCheckedAsync(id: String): CompletableFuture<ModuleActionResult> {
        return reloadCheckedAsync(id, ReloadStrategy.SAFE)
    }

    fun reloadCheckedAsync(id: String, strategy: ReloadStrategy): CompletableFuture<ModuleActionResult> {
        val key = key(id)

        if (!hasKnownModule(id)) {
            return CompletableFuture.completedFuture(
                action(false, "module.actions.not_found", "module" to id)
            )
        }

        if (resolveModuleJar(id) == null) {
            return CompletableFuture.completedFuture(
                action(false, "module.actions.file_not_found", "module" to id)
            )
        }

        return reloadAsync(id, strategy).thenApply { result ->
            if (result.success && !modules.containsKey(key)) {
                action(false, "module.actions.reload_failed", "module" to id)
            } else {
                result
            }
        }
    }

    private fun backupRestore(backup: Map<String, Pair<ModuleDescription?, File?>>) {
        backup.forEach { (modId, pair) ->
            val (desc, file) = pair
            if (desc != null && file != null) {
                descriptions[modId] = desc
                moduleFiles[modId] = file
            }
        }
    }

    // ================= INFO =================

    fun getModules(): List<ModuleView> {
        return descriptions.values.map {
            val key = key(it.id)
            val lifecycle = lifecycles[key]?.snapshot()

            ModuleView(
                id = it.id,
                name = it.name,
                version = it.version,
                enabled = enabled.contains(key),
                hasNew = recentlyLoaded.contains(key),
                depends = it.requiredDependencies().map { requirement -> requirement.name },
                softDepends = it.optionalDependencies().map { requirement -> requirement.name },
                state = lifecycle?.state?.name ?: (if (enabled.contains(key)) "ENABLED" else "DISCOVERED"),
                dependencies = it.requirements().map { requirement ->
                    if (requirement.constraint.isUnbounded) {
                        requirement.name
                    } else {
                        "${requirement.name} ${requirement.constraint.expression}"
                    }
                },
                lastError = lifecycle?.lastError,
                loadTimeMs = lifecycle?.loadTimeMs ?: -1
            )
        }
    }

    fun getFormattedList(): List<String> {
        if (descriptions.isEmpty()) {
            return listOf("Nenhum módulo encontrado.")
        }

        return descriptions.values.map { desc ->
            val key = key(desc.id)
            val state = lifecycles[key]?.state?.name
                ?: if (enabled.contains(key)) "ENABLED" else "DISCOVERED"
            val color = if (enabled.contains(key)) "§a" else "§c"

            "§7- §f${desc.id} §8(§b${desc.version}§8) §7- $color$state"
        }
    }

    fun getDependents(moduleId: String): List<String> {
        syncGraph()
        return dependencyGraph.directDependents(moduleId).toList()
    }

    fun getAllDependents(id: String, visited: MutableSet<String> = mutableSetOf<String>()): List<String> {
        syncGraph()
        return dependencyGraph.transitiveDependents(id).toList()
    }

    // ================= OBSERVABILITY =================

    fun getServices(id: String): List<net.lazz.core.services.module.runtime.ServiceInfo> {
        return typedServices.snapshotFor(key(id))
    }

    fun getReloadHistory(id: String): List<ReloadRecord> = reloadHistory.forModule(id)

    fun lastReload(id: String): ReloadRecord? = reloadHistory.lastFor(id)

    fun listBackups(id: String): List<ModuleBackup> = backupStore.list(key(id))

    fun dependenciesReport(id: String): String {
        syncGraph()
        val desc = descriptions[key(id)]
            ?: return "Module '$id' is not installed."

        val required = desc.requiredDependencies()
        val optional = desc.optionalDependencies()
        val directDependents = dependencyGraph.directDependents(id)
        val transitiveDependents = dependencyGraph.transitiveDependents(id)
        val transitiveDependencies = dependencyGraph.dependenciesOf(id, true, true)

        return buildString {
            appendLine("Module: ${desc.id} v${desc.version}")
            appendLine("Required dependencies:")
            if (required.isEmpty()) appendLine("  - none") else required.forEach {
                val installed = descriptions[it.name.lowercase()]
                appendLine("  - ${it.name} ${it.constraint.expression} -> " +
                    (installed?.let { installedVersion -> "v${installedVersion.version}" } ?: "MISSING"))
            }
            appendLine("Optional dependencies:")
            if (optional.isEmpty()) appendLine("  - none") else optional.forEach {
                val installed = descriptions[it.name.lowercase()]
                appendLine("  - ${it.name} ${it.constraint.expression} -> " +
                    (installed?.let { installedVersion -> "v${installedVersion.version}" } ?: "not installed"))
            }
            appendLine("Transitive dependencies: ${transitiveDependencies.joinToString(", ").ifEmpty { "none" }}")
            appendLine("Direct dependents: ${directDependents.joinToString(", ").ifEmpty { "none" }}")
            appendLine("Transitive dependents: ${transitiveDependents.joinToString(", ").ifEmpty { "none" }}")
            appendLine("Exported packages: ${desc.exports.joinToString(", ").ifEmpty { "none" }}")
        }
    }

    fun reloadPlanReport(id: String, strategy: ReloadStrategy = ReloadStrategy.SAFE): String {
        val plan = buildReloadPlan(id, strategy)

        return buildString {
            appendLine("Reload plan for ${plan.target} ($strategy)")
            appendLine("Affected modules: ${plan.affected.joinToString(", ").ifEmpty { "none" }}")
            appendLine("Unload order: ${plan.unloadOrder.joinToString(" -> ").ifEmpty { "none" }}")
            appendLine("Load order: ${plan.loadOrder.joinToString(" -> ").ifEmpty { "none" }}")
            appendLine("Can proceed: ${plan.canProceed}")
            if (plan.issues.isNotEmpty()) {
                appendLine("Blocking issues:")
                plan.issues.forEach { appendLine("  - ${it.message}") }
            }
            if (plan.warnings.isNotEmpty()) {
                appendLine("Warnings:")
                plan.warnings.forEach { appendLine("  - ${it.message}") }
            }
        }
    }

    fun diagnose(id: String): String {
        val moduleKey = key(id)
        val desc = descriptions[moduleKey]
            ?: return "Module '$id' is not installed."

        val lifecycle = lifecycles[moduleKey]?.snapshot()
        val loader = classLoaders[moduleKey]
        val context = moduleContexts[moduleKey]
        val services = typedServices.snapshotFor(moduleKey)
        val backups = backupStore.list(moduleKey)
        val lastReload = reloadHistory.lastFor(moduleKey)

        return buildString {
                appendLine("== Module ${desc.id} ==")
                appendLine("Name: ${desc.name}")
                appendLine("Version: ${desc.version}")
                appendLine("State: ${lifecycle?.state ?: "UNKNOWN"} (generation ${lifecycle?.generation ?: 0})")
                appendLine("Enabled: ${enabled.contains(moduleKey)}")
                appendLine("Loaded: ${modules.containsKey(moduleKey)}")
                appendLine("Load time: ${lifecycle?.loadTimeMs?.takeIf { it >= 0 }?.let { "${it}ms" } ?: "n/a"}")
                appendLine("Jar: ${moduleFiles[moduleKey]?.absolutePath ?: "not resolved"}")
                appendLine("Main: ${desc.main}")
                appendLine("Package: ${desc.packageName}")
                appendLine("Exports: ${desc.exports.joinToString(", ").ifEmpty { "none" }}")
                appendLine("Dependencies: ${desc.requirements().joinToString(", ").ifEmpty { "none" }}")
                appendLine("Services: ${services.joinToString(", ") { "${it.contract} [${it.state}, leases=${it.activeLeases}]" }.ifEmpty { "none" }}")
                appendLine("Resources: ${context?.resources?.activeNames()?.joinToString(", ")?.ifEmpty { "none" } ?: "context not loaded"}")
                appendLine("ClassLoader: ${loader?.describe()?.let { "${it.parent}, shared=${it.sharedPackages}, closed=${it.closed}" } ?: "not loaded"}")
                appendLine("Last error: ${lifecycle?.lastError ?: "none"}")
                appendLine("Last resource error: ${lastResourceErrors[moduleKey] ?: "none"}")
                appendLine("Backups: ${backups.size} (latest=${backups.maxByOrNull { it.createdAt }?.version ?: "none"})")
                appendLine("Last reload: ${lastReload?.let { "${it.outcome} in ${it.durationMs}ms (${it.error ?: "ok"})" } ?: "never"}")
                if (lifecycle != null && lifecycle.history.isNotEmpty()) {
                    appendLine("Lifecycle history:")
                    lifecycle.history.takeLast(8).forEach {
                        appendLine("  ${it.from} -> ${it.to}${it.reason?.let { reason -> " ($reason)" } ?: ""}")
                    }
                }
            }
    }

    fun healthReport(): String {
            syncGraph()
            val validation = dependencyGraph.validate()
            val services = typedServices.snapshot()
            val failed = descriptions.keys.filter { lifecycles[it]?.state == ModuleState.FAILED }
            val unloaded = descriptions.keys.filter { lifecycles[it]?.state == ModuleState.UNLOADED }

            return buildString {
                appendLine("== LazzEngine module health ==")
                appendLine("Installed: ${descriptions.size}")
                appendLine("Loaded: ${modules.size}")
                appendLine("Enabled: ${enabled.size}")
                appendLine("Failed: ${failed.size}${if (failed.isEmpty()) "" else " (${failed.joinToString(", ")})"}")
                appendLine("Unloaded: ${unloaded.size}")
                appendLine("Class loaders: ${classLoaders.size}")
                appendLine("Typed services: ${services.size} (available=${services.count { it.state == net.lazz.core.services.module.runtime.ServiceState.AVAILABLE }})")
                appendLine("Active service leases: ${services.sumOf { it.activeLeases }}")
                appendLine("Reloads (last ${reloadHistory.all().size}): " +
                    reloadHistory.all().groupingBy { it.outcome }.eachCount().entries.joinToString(", ") { "${it.key}=${it.value}" })
                appendLine("Graph: ${if (validation.isValid) "OK" else "BLOCKED"}")
                validation.issues.forEach { appendLine("  - [${if (it.blocking) "ERROR" else "WARN"}] ${it.message}") }
                appendLine("Reload in progress: ${reloadInProgress ?: "no"}")
            }
    }

    fun getDescription(id: String): ModuleDescription? {
        return descriptions[key(id)]
    }

    fun isEnabled(id: String): Boolean {
        return enabled.contains(key(id))
    }

    fun isLoading(id: String): Boolean {
        return loading.contains(key(id))
    }

    fun isLoaded(id: String): Boolean {
        return modules.containsKey(key(id))
    }

    fun getContext(id: String): ModuleContext? {
        return moduleContexts[key(id)]
    }

    fun hasSoftDepend(moduleId: String, target: String): Boolean {
        val desc = descriptions[key(moduleId)] ?: return false
        return desc.optionalDependencies().any { it.name.equals(target, ignoreCase = true) }
    }

    fun getCommands(id: String): List<ModuleCommandInfo> {
        val context = getContext(id) ?: return emptyList()
        return context.commandRegistry.getCommands()
    }

    fun getPermissions(id: String): List<String> {
        val context = getContext(id)

        val commandPermissions = getCommands(id)
            .flatMap { command ->
                buildList {
                    command.permission?.let(::add)
                    addAll(command.subCommandPermissions.values)
                    command.cooldownBypassPermission?.let(::add)
                }
            }

        val extraPermissions = context?.getRegisteredPermissions().orEmpty()

        return (commandPermissions + extraPermissions)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
    }

    fun registerMenuButton(moduleId: String, button: ModuleMenuButton) {
        val key = key(moduleId)

        if (!modules.containsKey(key)) {
            logger.error("Tentativa de registrar botão para módulo inexistente: $moduleId")
            return
        }

        ModuleMenuButtonRegistry.register(key, button)
        SmartInventorySyncRegistry.refresh(plugin, "modules", "module:$key")
    }

    fun unregisterMenuButton(moduleId: String, button: ModuleMenuButton) {
        val key = key(moduleId)
        ModuleMenuButtonRegistry.unregister(key, button)
        SmartInventorySyncRegistry.refresh(plugin, "modules", "module:$key")
    }

    fun unregisterMenuButtons(moduleId: String) {
        val key = key(moduleId)
        ModuleMenuButtonRegistry.unregisterAll(key)
        SmartInventorySyncRegistry.refresh(plugin, "modules", "module:$key")
    }

    fun getCooldown(): CooldownManager {
        return cooldownManager
    }
}
