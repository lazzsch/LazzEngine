package net.lazz.core.services.user

import net.lazz.core.Core
import net.lazz.core.annotation.DependsOn
import net.lazz.core.annotation.OnDisable
import net.lazz.core.annotation.OnEnable
import net.lazz.core.annotation.Service
import net.lazz.core.services.database.DatabaseService
import net.lazz.core.services.geo.GeoIPService
import net.lazz.core.services.language.LanguageService
import net.lazz.core.services.log.ServiceLogger
import net.lazz.core.services.restart.RestartService
import net.lazz.core.services.task.TaskService
import net.lazz.core.services.user.data.UserDataProvider
import net.lazz.core.services.user.data.UserDataProviderRegistry
import net.lazz.core.services.user.loader.UserLoader
import net.lazz.core.services.user.repository.UserRepository
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.Bukkit
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.AsyncPlayerPreLoginEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.locks.ReentrantLock
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.minutes

@Service
@DependsOn(DatabaseService::class, TaskService::class, GeoIPService::class, LanguageService::class, RestartService::class)
class UserService(
    val plugin: Core,
    private val databaseService: DatabaseService,
    private val taskService: TaskService,
    private val geoIPService: GeoIPService,
    private val languageService: LanguageService,
    private val restartService: RestartService
) : Listener {

    val logger = ServiceLogger(plugin.logService, "UserService")

    private lateinit var repository: UserRepository
    private lateinit var loader: UserLoader

    /**
     * Usuarios pre-carregados ou online.
     */
    private val users = ConcurrentHashMap<UUID, User>()

    /**
     * Usuarios que finalizaram o processo de join.
     */
    private val activeUsers = ConcurrentHashMap.newKeySet<UUID>()
    private val preloadedUsers = ConcurrentHashMap<UUID, Long>()

    private val savingUsers = ConcurrentHashMap<UUID, Boolean>()
    private val pendingSave = ConcurrentHashMap<UUID, Boolean>()
    private val saveLocks = ConcurrentHashMap<UUID, ReentrantLock>()

    /**
     * Controle de unload em andamento.
     */
    private val unloadingUsers = ConcurrentHashMap<UUID, CompletableFuture<Void>>()

    private companion object {
        private const val PRELOAD_CLEANUP_DELAY_TICKS = 20L * 30L
    }

    private fun saveLock(uuid: UUID): ReentrantLock =
        saveLocks.computeIfAbsent(uuid) { ReentrantLock() }

    @OnEnable
    fun onEnable() {
        repository = UserRepository(databaseService)
        loader = UserLoader(this, taskService)

        Bukkit.getPluginManager().registerEvents(this, plugin)

        startAutoSaveTask()
        logger.info("Initialized")
    }

    @OnDisable
    fun onDisable() {
        saveAll(isShutdown = true)

        users.clear()
        activeUsers.clear()
        preloadedUsers.clear()
        savingUsers.clear()
        pendingSave.clear()
        saveLocks.clear()
        unloadingUsers.clear()

        logger.info("Shutting down")
    }

    /**
     * Agenda o salvamento automatico de todos os usuarios a cada 10 minutos.
     */
    private fun startAutoSaveTask() {
        val interval = 10.minutes

        taskService.runTimerAsync("user-autosave", interval) {
            if (users.isEmpty()) return@runTimerAsync

            val start = System.currentTimeMillis()

            saveAll()

            val duration = System.currentTimeMillis() - start
            logger.info("Auto-save processed for ${users.size} users in ${duration}ms.")
        }
    }

    fun get(uuid: UUID): User? = users[uuid]

    /**
     * Retorna somente se o perfil estiver realmente pronto para uso.
     */
    fun getLoaded(uuid: UUID): User? {
        val user = users[uuid] ?: return null
        return if (user.loaded && activeUsers.contains(uuid)) user else null
    }

    fun getLanguage(uuid: UUID): String {
        return users[uuid]?.getLanguage() ?: languageService.defaultLanguage
    }

    fun getLanguageOrDefault(uuid: UUID, fallback: String): String {
        return users[uuid]?.getLanguage() ?: fallback
    }

    fun getAll(): Collection<User> = users.values

    // ================= INTERNAL =================

    private fun resolveId(type: KClass<*>): String {
        val annotation = type.java.getAnnotation(
            net.lazz.core.services.module.service.userdata.UserData::class.java
        )

        return annotation?.id
            ?.ifEmpty { type.simpleName!!.lowercase() }
            ?: type.simpleName!!.lowercase()
    }

    private fun clearUserState(uuid: UUID, cancelPreloadTask: Boolean = true) {
        activeUsers.remove(uuid)

        if (::loader.isInitialized) {
            loader.forceCleanup(uuid)
        }

        if (cancelPreloadTask) {
            taskService.cancel(preloadCleanupTaskName(uuid))
        }
        users.remove(uuid)?.markUnloaded()
        preloadedUsers.remove(uuid)
        pendingSave.remove(uuid)
        savingUsers.remove(uuid)
        repository.remove(uuid)
        saveLocks.remove(uuid)
    }

    private fun preloadCleanupTaskName(uuid: UUID): String = "user-preload-timeout-$uuid"

    private fun schedulePreloadCleanup(uuid: UUID) {
        val startedAt = preloadedUsers[uuid] ?: return
        val taskName = preloadCleanupTaskName(uuid)

        taskService.runSyncLater(taskName, PRELOAD_CLEANUP_DELAY_TICKS, profile = false) {
            val user = users[uuid] ?: return@runSyncLater

            if (activeUsers.contains(uuid)) return@runSyncLater
            if (loader.isLoading(uuid)) return@runSyncLater

            val currentPlayer = Bukkit.getPlayer(uuid)
            if (currentPlayer?.isOnline == true) return@runSyncLater
            if (preloadedUsers[uuid] != startedAt) return@runSyncLater
            if (users[uuid] !== user) return@runSyncLater

            clearUserState(uuid, cancelPreloadTask = false)
            logger.warn("Preloaded profile for $uuid expired before join completed.")
        }
    }

    private fun resolveJoinFailureMessageKey(throwable: Throwable): String {
        val cause = (throwable as? CompletionException)?.cause ?: throwable
        return if (cause is TimeoutException) "user.load.timeout" else "user.load.apply_error"
    }

    // ================= PROVIDER SYNC =================

    fun applyProviderToAll(
        type: KClass<*>,
        provider: UserDataProvider<*>,
        providerId: String? = null
    ): CompletableFuture<Void> {

        val id = providerId?.lowercase() ?: resolveId(type)

        val realProvider = UserDataProviderRegistry.get<Any>(id)
            ?: return CompletableFuture.completedFuture(null)

        val futures = users.values.map { user ->
            CompletableFuture.runAsync {
                if (user.has(id)) return@runAsync

                try {
                    val docs = repository.getDocumentsOrNull(user) ?: return@runAsync
                    val (global, server) = docs

                    val data = realProvider.load(user.uuid, global, server)
                    user.set(id, data)

                } catch (ex: Exception) {
                    logger.error("Error applying $id to ${user.uuid}: ${ex.message}")
                    ex.printStackTrace()
                }
            }
        }

        return CompletableFuture.allOf(*futures.toTypedArray())
    }

    fun removeProviderFromAll(
        type: KClass<*>,
        provider: UserDataProvider<*>,
        providerId: String? = null
    ): CompletableFuture<Void> {

        val id = providerId?.lowercase() ?: resolveId(type)

        val realProvider = UserDataProviderRegistry.get<Any>(id)
            ?: return CompletableFuture.completedFuture(null)

        val futures = users.values.mapNotNull { user ->
            val data = user.get<Any>(id) ?: return@mapNotNull null

            CompletableFuture.runAsync {
                try {
                    val docs = repository.getDocumentsOrNull(user) ?: return@runAsync
                    val (global, server) = docs

                    realProvider.save(user, data, global, server)
                    repository.saveDocuments(user, global, server)

                } catch (ex: Exception) {
                    logger.error("Error saving $id for ${user.uuid}: ${ex.message}")
                    ex.printStackTrace()
                } finally {
                    user.remove(id)
                }
            }
        }

        return CompletableFuture.allOf(*futures.toTypedArray())
    }

    // ================= LOGIN FLOW =================

    @EventHandler(priority = EventPriority.LOWEST)
    fun onPreLogin(event: AsyncPlayerPreLoginEvent) {
        val ip = event.address.hostAddress
        val uuid = event.uniqueId
        val name = event.name
        val premium = !name.endsWith("*")

        val nativeLanguage = try {
            if (ip == null) languageService.defaultLanguage
            else geoIPService.getLanguageByIP(ip, languageService.defaultLanguage)
        } catch (_: Exception) {
            languageService.defaultLanguage
        }

        restartService.takeIf { it.isJoinBlocked() }
            ?.let { restart ->
                event.disallow(
                    AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    LegacyComponentSerializer.legacySection()
                        .deserialize(restart.getJoinBlockedMessage(nativeLanguage))
                )
                return
            }

        if (!awaitUserUnload(uuid)) {
            event.disallow(
                AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                LegacyComponentSerializer.legacySection().deserialize(
                    languageService.getMessage(
                        "core",
                        nativeLanguage,
                        "user.load.unloading"
                    )
                )
            )
            return
        }

        try {
            val (user, global, server) = repository.loadBase(uuid, name, premium, nativeLanguage)

            user.injectLanguageService(languageService)

            UserDataProviderRegistry.getAllById().forEach { (id, provider) ->

                @Suppress("UNCHECKED_CAST")
                val castedProvider = provider as UserDataProvider<Any>

                val data = castedProvider.load(uuid, global, server)
                user.set(id, data)
            }

            if (event.loginResult != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
                repository.remove(uuid)
                return
            }

            user.markLoaded()
            users[uuid] = user
            preloadedUsers[uuid] = System.currentTimeMillis()
            schedulePreloadCleanup(uuid)

        } catch (ex: Exception) {
            logger.error("Erro loading ${event.name}: ${ex.message}")
            ex.printStackTrace()

            event.disallow(
                AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                LegacyComponentSerializer.legacySection().deserialize(
                    languageService.getMessage(
                        "core",
                        nativeLanguage,
                        "user.load.apply_error"
                    )
                )
            )
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onPreLoginFinal(event: AsyncPlayerPreLoginEvent) {
        if (event.loginResult == AsyncPlayerPreLoginEvent.Result.ALLOWED) return

        val uuid = event.uniqueId

        if (!users.containsKey(uuid)) return

        clearUserState(uuid)
        logger.warn("PreLogin denied for ${event.name}, preloaded profile cleaned immediately.")
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onJoin(event: PlayerJoinEvent) {
        val uuid = event.player.uniqueId
        val user = users[uuid] ?: return

        activeUsers.remove(uuid)

        loader.load(event.player, user).whenComplete { _, throwable ->
            plugin.server.scheduler.runTask(plugin, Runnable {
                if (!plugin.isEnabled) {
                    return@Runnable
                }

                val currentPlayer = Bukkit.getPlayer(uuid)
                val currentUser = users[uuid]

                if (currentUser !== user) {
                    return@Runnable
                }

                if (throwable == null) {
                    if (currentPlayer != null && currentPlayer.isOnline && user.loaded) {
                        activeUsers.add(uuid)
                    }
                    return@Runnable
                }

                val cause = (throwable as? CompletionException)?.cause ?: throwable
                if (cause is CancellationException || currentPlayer == null || !currentPlayer.isOnline) {
                    return@Runnable
                }

                logger.error("Join load error ${currentPlayer.name}: ${cause.message}")
                cause.printStackTrace()

                clearUserState(uuid)
                currentPlayer.kick(
                    LegacyComponentSerializer.legacySection().deserialize(
                        user.coreGetMsg(resolveJoinFailureMessageKey(cause))
                    )
                )
            })
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onQuit(event: PlayerQuitEvent) {
        val uuid = event.player.uniqueId
        val user = users[uuid] ?: return

        val unloadFuture = CompletableFuture<Void>()
        unloadingUsers[uuid] = unloadFuture

        try {
            flushUserOnQuit(user)
            unloadFuture.complete(null)
        } catch (ex: Exception) {
            unloadFuture.completeExceptionally(ex)
            throw ex
        } finally {
            unloadingUsers.remove(uuid)
        }
    }

    // ================= SAVE =================

    private fun saveInternal(user: User) {
        if (!user.loaded) {
            logger.warn("Skipping save for ${user.uuid} (not loaded)")
            return
        }

        val docs = repository.getDocumentsOrNull(user)

        if (docs == null) {
            logger.warn("Skipping save for ${user.uuid} (documents not cached)")
            return
        }

        val (global, server) = docs

        if (user.isLanguageDefined()) {
            global.set("language", user.getLanguage())
        }

        user.getAllDataById().forEach { (id, data) ->
            @Suppress("UNCHECKED_CAST")
            val provider = UserDataProviderRegistry.get<Any>(id) ?: return@forEach

            try {
                provider.save(user, data, global, server)
            } catch (ex: Exception) {
                logger.error("Error saving $id for ${user.uuid}: ${ex.message}")
            }
        }

        repository.saveDocuments(user, global, server)
    }

    /**
     * Espera unload sem usar sleep/thread manual.
     */
    private fun awaitUserUnload(uuid: UUID, timeoutMillis: Long = 5000L): Boolean {
        val unloadFuture = unloadingUsers[uuid]

        if (unloadFuture == null) {
            if (!users.containsKey(uuid)) {
                return true
            }

            val preloadStartedAt = preloadedUsers[uuid] ?: System.currentTimeMillis()
            val stalePreload = !activeUsers.contains(uuid) &&
                !loader.isLoading(uuid) &&
                (System.currentTimeMillis() - preloadStartedAt) >= 15000L

            if (stalePreload) {
                logger.warn("Detected stale preload for $uuid, cleaning cached state before login.")
                clearUserState(uuid)
                return true
            }

            return false
        }

        return try {
            unloadFuture.get(timeoutMillis, TimeUnit.MILLISECONDS)
            !users.containsKey(uuid)
        } catch (_: TimeoutException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun flushUserOnQuit(user: User) {
        val uuid = user.uuid

        try {
            saveNow(user)
        } catch (ex: Exception) {
            logger.error(
                "Quit save error ${user.uuid}: ${ex.javaClass.simpleName}: ${ex.message ?: "no message"}"
            )
            ex.printStackTrace()
        } finally {
            clearUserState(uuid)
        }
    }

    fun save(user: User) {
        val uuid = user.uuid
        val lock = saveLock(uuid)

        if (savingUsers.putIfAbsent(uuid, true) != null) {
            pendingSave[uuid] = true
            return
        }

        taskService.runAsync("save-user-$uuid") {
            try {
                lock.lock()
                try {
                    do {
                        pendingSave.remove(uuid)

                        try {
                            saveInternal(user)
                        } catch (ex: Exception) {
                            logger.error("Async save error $uuid: ${ex.message}")
                            ex.printStackTrace()
                        }

                    } while (pendingSave.remove(uuid) == true)
                } finally {
                    lock.unlock()
                }
            } finally {
                savingUsers.remove(uuid)
            }
        }
    }

    private fun saveNow(user: User) {
        val uuid = user.uuid
        val lock = saveLock(uuid)

        lock.lock()
        try {
            pendingSave.remove(uuid)
            saveInternal(user)
        } finally {
            lock.unlock()
        }
    }

    fun saveAll(isShutdown: Boolean = false) {
        val totalUsers = users.size
        if (totalUsers == 0) return

        if (isShutdown) {
            val start = System.currentTimeMillis()

            users.values.forEach { user ->
                try {
                    saveInternal(user)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            val duration = System.currentTimeMillis() - start
            logger.info("Shutdown Save: $totalUsers players saved in ${duration}ms.")
            return
        }

        val start = System.currentTimeMillis()
        val iterator = users.values.iterator()
        val playersPerTick = 5
        var actualSaved = 0

        taskService.runTimerSync("autosave-cycle", 1L, 1L) {
            var processedInThisTick = 0

            while (iterator.hasNext() && processedInThisTick < playersPerTick) {
                val user = iterator.next()

                val player = Bukkit.getPlayer(user.uuid)
                if (player != null && player.isOnline && activeUsers.contains(user.uuid)) {
                    save(user)
                    actualSaved++
                }

                processedInThisTick++
            }

            if (!iterator.hasNext()) {
                taskService.cancel("autosave-cycle")
                val duration = System.currentTimeMillis() - start
                logger.info(
                    "Auto Save: $actualSaved online players saved in ${duration}ms. (Ignored: ${totalUsers - actualSaved})"
                )
            }
        }
    }
}
