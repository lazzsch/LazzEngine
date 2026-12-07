package net.lazz.modules.sharkspawners.service

import net.lazz.core.Core
import net.lazz.core.services.file.FileService
import net.lazz.core.services.language.LanguageService
import net.lazz.core.services.smartiventory.SmartInventorySyncRegistry
import net.lazz.core.services.task.TaskService
import net.lazz.core.services.user.UserService
import net.lazz.core.util.PlayerSession
import net.lazz.modules.sharkspawners.model.RemovalLogEntry
import net.lazz.modules.sharkspawners.session.SharkSpawnersInputSession
import org.bukkit.Bukkit
import org.bukkit.Chunk
import org.bukkit.Material
import org.bukkit.block.Block
import org.bukkit.block.CreatureSpawner
import org.bukkit.entity.EntityType
import org.bukkit.entity.Monster
import org.bukkit.entity.Player
import org.bukkit.scheduler.BukkitTask
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicLong

class SharkSpawnersService(
    val plugin: Core,
    private val languageService: LanguageService,
    private val userService: UserService,
    fileService: FileService,
    private val taskService: TaskService
) {

    enum class RemovalMode {
        GLOBAL,
        PER_MOB
    }

    private data class QueuedChunk(
        val worldName: String,
        val x: Int,
        val z: Int,
        val key: Long
    )

    private data class AreaSpawnerCandidate(
        val worldName: String,
        val chunkX: Int,
        val chunkZ: Int,
        val spawner: CreatureSpawner,
        val type: EntityType
    )

    private data class PendingInput(
        val timeoutTask: BukkitTask,
        val session: PlayerSession,
        val handler: (Player, String) -> Unit
    )

    private val moduleId = "sharkspawners"
    private val logPrefix = "SharkSpawners"
    private val legacyColorPattern = Regex("§.")
    private val config = fileService.getYaml("modules/sharkspawners/config.yml").ensureDefaults()
    private val removalLogFile = fileService.getYaml("modules/sharkspawners/removal-logs.yml")
    private val queuedChunks = ConcurrentLinkedQueue<QueuedChunk>()
    private val queuedKeys = ConcurrentHashMap.newKeySet<Long>()
    private val pendingInputs = ConcurrentHashMap<UUID, PendingInput>()
    private val totalIdentified = AtomicLong(0)
    private val totalRemoved = AtomicLong(0)
    private val totalKept = AtomicLong(0)
    private val removalLogLock = Any()
    private val removalLogFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneId.systemDefault())
    private val removalLogs = mutableMapOf<String, MutableList<RemovalLogEntry>>()

    @Volatile
    private var workerRunning = false

    private val monsterTypesCache: List<EntityType> by lazy {
        EntityType.entries
            .filter { isMonsterType(it) }
            .sortedBy { it.name }
    }

    init {
        normalizeConfig(save = true)
        reloadRemovalLogsFromFile()
    }

    fun start() {
        plugin.logger.info(
            "[$logPrefix] ${
                getConsoleMessage(
                    "console.start",
                    "mobs" to monsterTypesCache.size,
                    "worlds" to getConfiguredWorlds().size
                )
            }"
        )
    }

    fun shutdown() {
        stopWorker()
        clearPendingInputs()
        queuedChunks.clear()
        queuedKeys.clear()
        saveRemovalLogs()
    }

    fun reloadConfigAsync(after: (() -> Unit)? = null) {
        config.reloadAsync {
            normalizeConfig(save = true)
            notifyMenus()
            after?.invoke()
        }
    }

    fun reloadLanguagesAsync(after: (() -> Unit)? = null) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable {
            try {
                languageService.reloadModule(moduleId)
            } finally {
                Bukkit.getScheduler().runTask(plugin, Runnable {
                    notifyMenus()
                    after?.invoke()
                })
            }
        })
    }

    fun isDebugEnabled(): Boolean {
        return config.get().getBoolean("debug", false)
    }

    fun isVerboseEnabled(): Boolean {
        return config.get().getBoolean("verbose", true)
    }

    fun toggleDebug(): Boolean {
        val enabled = !isDebugEnabled()
        config.set("debug", enabled).saveAsync()
        notifyMenus()
        return enabled
    }

    fun toggleVerbose(): Boolean {
        val enabled = !isVerboseEnabled()
        config.set("verbose", enabled).saveAsync()
        notifyMenus()
        return enabled
    }

    fun addConfiguredWorld(worldName: String): Boolean {
        val normalized = worldName.trim()
        if (normalized.isBlank()) return false

        val worlds = getConfiguredWorlds().toMutableList()
        if (worlds.any { it.equals(normalized, true) }) {
            return false
        }

        worlds.add(normalized)
        config.set("scan.worlds", worlds).saveAsync()
        clearDisabledWorld(normalized)
        notifyMenus()
        return true
    }

    fun removeConfiguredWorld(worldName: String): Boolean {
        val normalized = worldName.trim()
        if (normalized.isBlank()) return false

        val worlds = getConfiguredWorlds().toMutableList()
        val index = worlds.indexOfFirst { it.equals(normalized, true) }

        if (index < 0) {
            return false
        }

        worlds.removeAt(index)
        config.set("scan.worlds", worlds).saveAsync()
        clearDisabledWorld(normalized)
        removeWorldLogs(normalized)
        notifyMenus()
        return true
    }

    fun getDisabledWorlds(): List<String> {
        return config.get().getStringList("scan.disabled-worlds")
            .mapNotNull { value -> value.trim().takeIf { it.isNotEmpty() } }
            .distinctBy { it.lowercase() }
    }

    fun isWorldConfigured(worldName: String): Boolean {
        return getConfiguredWorlds().any { it.equals(worldName, true) }
    }

    fun getRemovalMode(): RemovalMode {
        val raw = config.get().getString("scan.mode")?.uppercase() ?: RemovalMode.GLOBAL.name

        return runCatching { RemovalMode.valueOf(raw) }
            .getOrDefault(RemovalMode.GLOBAL)
    }

    fun toggleRemovalMode(): RemovalMode {
        val next = when (getRemovalMode()) {
            RemovalMode.GLOBAL -> RemovalMode.PER_MOB
            RemovalMode.PER_MOB -> RemovalMode.GLOBAL
        }

        setRemovalMode(next)
        return next
    }

    fun setRemovalMode(mode: RemovalMode) {
        config.set("scan.mode", mode.name).saveAsync()
        notifyMenus()
    }

    fun getGlobalPercentage(): Int {
        return config.get().getInt("scan.global-percentage", 0).coerceIn(0, 100)
    }

    fun setGlobalPercentage(value: Int): Int {
        val normalized = value.coerceIn(0, 100)
        config.set("scan.global-percentage", normalized).saveAsync()
        notifyMenus()
        return normalized
    }

    fun adjustGlobalPercentage(delta: Int): Int {
        return setGlobalPercentage(getGlobalPercentage() + delta)
    }

    fun getRemovalChunkArea(): Int {
        return config.get().getInt("scan.chunk-area", 1).coerceIn(1, 4)
    }

    fun setRemovalChunkArea(value: Int): Int {
        val normalized = value.coerceIn(1, 4)
        config.set("scan.chunk-area", normalized).saveAsync()
        notifyMenus()
        return normalized
    }

    fun adjustRemovalChunkArea(delta: Int): Int {
        return setRemovalChunkArea(getRemovalChunkArea() + delta)
    }

    fun getRemovalChunkAreaLabel(): String {
        val size = getRemovalChunkArea()
        val total = size * size
        return "${size}x${size} ($total chunks)"
    }

    fun getRemovalCountPerArea(): Int {
        return config.get().getInt("scan.removals-per-area", 1).coerceIn(1, 64)
    }

    fun setRemovalCountPerArea(value: Int): Int {
        val normalized = value.coerceIn(1, 64)
        config.set("scan.removals-per-area", normalized).saveAsync()
        notifyMenus()
        return normalized
    }

    fun adjustRemovalCountPerArea(delta: Int): Int {
        return setRemovalCountPerArea(getRemovalCountPerArea() + delta)
    }

    fun getMobPercentage(type: EntityType): Int {
        return config.get().getInt("scan.mob-percentages.${type.name}", 0).coerceIn(0, 100)
    }

    fun setMobPercentage(type: EntityType, value: Int): Int {
        val normalized = value.coerceIn(0, 100)
        config.set("scan.mob-percentages.${type.name}", normalized).saveAsync()
        notifyMenus()
        return normalized
    }

    fun adjustMobPercentage(type: EntityType, delta: Int): Int {
        return setMobPercentage(type, getMobPercentage(type) + delta)
    }

    fun ensureMobEntry(type: EntityType): Boolean {
        if (!isMonsterType(type)) return false

        val path = "scan.mob-percentages.${type.name}"
        val yaml = config.get()

        if (yaml.contains(path)) {
            return false
        }

        config.set(path, 0).saveAsync()
        notifyMenus()
        return true
    }

    fun parseMonsterType(raw: String): EntityType? {
        val normalized = raw.trim()
            .replace(' ', '_')
            .replace('-', '_')
            .uppercase()

        return runCatching { EntityType.valueOf(normalized) }
            .getOrNull()
            ?.takeIf { isMonsterType(it) }
    }

    fun getConfiguredWorlds(): List<String> {
        return config.get().getStringList("scan.worlds")
            .mapNotNull { value ->
                value.trim().takeIf { it.isNotEmpty() }
            }
            .distinctBy { it.lowercase() }
    }

    fun isWorldEnabled(worldName: String): Boolean {
        if (!isWorldConfigured(worldName)) {
            return false
        }

        return getDisabledWorlds().none { it.equals(worldName, true) }
    }

    fun setWorldEnabled(worldName: String, enabled: Boolean): Boolean {
        val normalized = worldName.trim()
        if (normalized.isBlank()) return false
        if (!isWorldConfigured(normalized)) return false

        val disabledWorlds = getDisabledWorlds().toMutableList()
        val index = disabledWorlds.indexOfFirst { it.equals(normalized, true) }
        val currentlyEnabled = index < 0

        if (enabled == currentlyEnabled) {
            return enabled
        }

        if (enabled) {
            if (index >= 0) {
                disabledWorlds.removeAt(index)
            }
        } else if (index < 0) {
            disabledWorlds.add(normalized)
        }

        config.set("scan.disabled-worlds", disabledWorlds).saveAsync()
        notifyMenus()
        return enabled
    }

    fun enableWorld(worldName: String): Boolean {
        return setWorldEnabled(worldName, true)
    }

    fun disableWorld(worldName: String): Boolean {
        return setWorldEnabled(worldName, false)
    }

    fun toggleWorld(worldName: String): Boolean {
        return setWorldEnabled(worldName, !isWorldEnabled(worldName))
    }

    fun getRemovalLogEntries(worldName: String): List<RemovalLogEntry> {
        val key = normalizeWorldKey(worldName)

        return synchronized(removalLogLock) {
            removalLogs[key]
                ?.sortedByDescending { it.timestamp }
                ?: emptyList()
        }
    }

    fun formatRemovalTimestamp(timestamp: Long): String {
        return removalLogFormatter.format(Instant.ofEpochMilli(timestamp))
    }

    fun getSupportedMonsterTypes(): List<EntityType> {
        return monsterTypesCache
    }

    fun formatEntityType(type: EntityType): String {
        return type.name.lowercase()
            .split("_")
            .joinToString(" ") { part ->
                part.replaceFirstChar { char ->
                    char.titlecase()
                }
            }
    }

    fun formatEntityType(uuid: UUID, type: EntityType): String {
        val key = "entity_types.${type.name.lowercase()}"
        val translated = getMessage(uuid, key)

        return if (translated.contains("Missing:")) {
            formatEntityType(type)
        } else {
            translated
        }
    }

    fun getMenuTitle(player: Player): String {
        return getMessage(player.uniqueId, "config_menu.title")
    }

    fun getMessage(
        uuid: UUID,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String {
        val user = userService.getLoaded(uuid)

        return user?.getMessage(moduleId, key, *placeholders)
            ?: languageService.getMessage(moduleId, languageService.defaultLanguage, key, *placeholders)
    }

    fun getMessageList(
        uuid: UUID,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): List<String> {
        val user = userService.getLoaded(uuid)

        return user?.getMessageList(moduleId, key, *placeholders)
            ?: languageService.getMessageList(moduleId, languageService.defaultLanguage, key, *placeholders)
    }

    fun getConsoleMessage(
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String {
        val raw = languageService.getMessage(moduleId, languageService.defaultLanguage, key, *placeholders)
        return legacyColorPattern.replace(raw, "")
    }

    fun sendActionBar(
        player: Player,
        key: String,
        vararg placeholders: Pair<String, Any>
    ) {
        player.sendActionBar(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection().deserialize(
            getMessage(player.uniqueId, key, *placeholders)
        ))
    }

    fun requestInput(
        player: Player,
        timeoutTicks: Long = getInputTimeoutTicks(),
        handler: (Player, String) -> Unit
    ) {
        cancelInput(player.uniqueId, notify = false)

        val session = SharkSpawnersInputSession(plugin, player, this)
        val timeoutTask = Bukkit.getScheduler().runTaskLater(plugin, Runnable {
            val pending = pendingInputs.remove(player.uniqueId) ?: return@Runnable
            runCatching { pending.timeoutTask.cancel() }

            if (player.isOnline) {
                player.sendMessage(
                    getMessage(player.uniqueId, "input.messages.timeout")
                )
            }
            Bukkit.getScheduler().runTask(plugin, Runnable {
                pending.session.finish()
            })
        }, timeoutTicks.coerceAtLeast(20L))

        pendingInputs[player.uniqueId] = PendingInput(
            timeoutTask = timeoutTask,
            session = session,
            handler = handler
        )

        session.start()

        if (!session.isActive()) {
            pendingInputs.remove(player.uniqueId)?.timeoutTask?.cancel()
        }
    }

    fun acceptInput(uuid: UUID, raw: String): Boolean {
        val normalized = raw.trim()
        if (normalized.isBlank()) return false

        if (isCancelKeyword(normalized)) {
            cancelInput(uuid, notify = true)
            return true
        }

        val session = pendingInputs.remove(uuid) ?: return false
        session.timeoutTask.cancel()

        Bukkit.getScheduler().runTask(plugin, Runnable {
            try {
                session.session.finish()
            } finally {
                val player = Bukkit.getPlayer(uuid)
                if (player != null) {
                    session.handler(player, normalized)
                }
            }
        })

        return true
    }

    fun cancelInput(uuid: UUID, notify: Boolean = true, finishSession: Boolean = true): Boolean {
        val session = pendingInputs.remove(uuid) ?: return false
        session.timeoutTask.cancel()

        val task = Runnable {
            if (finishSession) {
                session.session.finish()
            }

            if (notify) {
                Bukkit.getPlayer(uuid)?.sendMessage(
                    getMessage(uuid, "input.messages.cancelled")
                )
            }
        }

        if (Bukkit.isPrimaryThread()) {
            task.run()
        } else {
            Bukkit.getScheduler().runTask(plugin, task)
        }

        return true
    }

    fun clearPendingInputs() {
        pendingInputs.keys.toList().forEach { cancelInput(it, notify = false, finishSession = true) }
        pendingInputs.clear()
    }

    fun queueChunkForScan(chunk: Chunk) {
        val worldName = chunk.world.name

        if (!isWorldEnabled(worldName)) {
            debug("Ignorando chunk ${chunk.x},${chunk.z} em $worldName (mundo desativado)")
            return
        }

        val key = chunk.chunkKey

        if (!queuedKeys.add(key)) {
            return
        }

        queuedChunks.add(
            QueuedChunk(
                worldName = worldName,
                x = chunk.x,
                z = chunk.z,
                key = key
            )
        )

        ensureWorker()
    }

    private fun ensureWorker() {
        if (workerRunning) return

        workerRunning = true

        taskService.runTimerSync("sharkspawners-scan-worker", 1L, 1L, profile = false) {
            if (queuedChunks.isEmpty()) {
                stopWorker()
                return@runTimerSync
            }

            drainQueue()

            if (queuedChunks.isEmpty()) {
                stopWorker()
            }
        }
    }

    private fun stopWorker() {
        if (!workerRunning) return

        workerRunning = false
        taskService.cancel("sharkspawners-scan-worker")
    }

    private fun drainQueue() {
        val budget = config.get().getInt("scan.chunks-per-tick", 4).coerceAtLeast(1)
        var processed = 0

        while (processed < budget) {
            val queued = queuedChunks.poll() ?: break
            queuedKeys.remove(queued.key)

            processChunk(queued)
            processed++
        }
    }

    private fun processChunk(queued: QueuedChunk) {
        val world = Bukkit.getWorld(queued.worldName) ?: return

        if (!isWorldEnabled(queued.worldName)) {
            debug("Ignorando chunk enfileirado ${queued.worldName} [${queued.x}, ${queued.z}] (mundo desativado)")
            return
        }

        val removalCountPerArea = getRemovalCountPerArea()
        var logChanged = false

        val areaSize = getRemovalChunkArea()

        if (removalCountPerArea <= 1) {
            for (xOffset in 0 until areaSize) {
                for (zOffset in 0 until areaSize) {
                    val chunkX = queued.x + xOffset
                    val chunkZ = queued.z + zOffset

                    if (!world.isChunkLoaded(chunkX, chunkZ)) {
                        debug("Ignorando chunk descarregado ${queued.worldName} [${chunkX}, ${chunkZ}]")
                        continue
                    }

                    val chunk = world.getChunkAt(chunkX, chunkZ)
                    if (processLoadedChunk(queued.worldName, chunk, chunkX, chunkZ)) {
                        logChanged = true
                    }
                }
            }

            if (logChanged) {
                saveRemovalLogs()
            }

            return
        }

        val candidatesByType = linkedMapOf<EntityType, MutableList<AreaSpawnerCandidate>>()

        for (xOffset in 0 until areaSize) {
            for (zOffset in 0 until areaSize) {
                val chunkX = queued.x + xOffset
                val chunkZ = queued.z + zOffset

                if (!world.isChunkLoaded(chunkX, chunkZ)) {
                    debug("Ignorando chunk descarregado ${queued.worldName} [${chunkX}, ${chunkZ}]")
                    continue
                }

                val chunk = world.getChunkAt(chunkX, chunkZ)
                collectChunkSpawners(queued.worldName, chunk, chunkX, chunkZ).forEach { candidate ->
                    candidatesByType.getOrPut(candidate.type) { mutableListOf() }.add(candidate)
                }
            }
        }

        if (candidatesByType.isEmpty()) {
            return
        }

        candidatesByType.entries
            .sortedBy { it.key.name }
            .forEach { (type, candidates) ->
                val percentage = resolveRemovalPercentage(type)
                val removalLimit = removalCountPerArea.coerceAtMost(candidates.size).coerceAtLeast(1)

                var remaining = candidates.size
                var removedForType = 0
                val removedLocations = mutableListOf<String>()

                for (candidate in candidates.shuffled()) {
                    if (removedForType >= removalLimit || remaining <= 1) {
                        break
                    }

                    val block = candidate.spawner.block

                    if (removeSpawner(candidate.spawner)) {
                        remaining--
                        removedForType++
                        removedLocations += formatBlockLocation(block)
                        recordRemovalEntry(candidate.worldName, candidate.chunkX, candidate.chunkZ, type, block)
                        logChanged = true
                    }
                }

                if (removedForType > 0 && isVerboseEnabled()) {
                    warnRemovalSummary(
                        worldName = queued.worldName,
                        chunkX = queued.x,
                        chunkZ = queued.z,
                        type = type,
                        originalCount = candidates.size,
                        removedCount = removedForType,
                        keptCount = remaining,
                        locations = removedLocations.joinToString(", ")
                    )
                }
            }

        if (logChanged) {
            saveRemovalLogs()
        }
    }

    private fun processLoadedChunk(
        worldName: String,
        chunk: Chunk,
        chunkX: Int,
        chunkZ: Int
    ): Boolean {
        val candidates = collectChunkSpawners(worldName, chunk, chunkX, chunkZ)
        var logChanged = false

        if (candidates.isNotEmpty()) {
            for ((type, list) in candidates.groupBy { it.type }) {
                val percentage = resolveRemovalPercentage(type)
                if (percentage <= 0) {
                    continue
                }

                val originalCount = list.size
                var remaining = list.size
                var removedForType = 0
                val removedLocations = mutableListOf<String>()

                for (candidate in list.shuffled()) {
                    if (remaining <= 1) {
                        break
                    }

                    val block = candidate.spawner.block

                    if (shouldRemove(percentage) && removeSpawner(candidate.spawner)) {
                        remaining--
                        removedForType++
                        removedLocations += formatBlockLocation(block)
                        recordRemovalEntry(candidate.worldName, candidate.chunkX, candidate.chunkZ, type, block)
                        logChanged = true
                    }
                }

                if (removedForType > 0 && isVerboseEnabled()) {
                    warnRemovalSummary(
                        worldName = worldName,
                        chunkX = chunkX,
                        chunkZ = chunkZ,
                        type = type,
                        originalCount = originalCount,
                        removedCount = removedForType,
                        keptCount = remaining,
                        locations = removedLocations.joinToString(", ")
                    )
                }
            }
        }

        return logChanged
    }

    private fun collectChunkSpawners(
        worldName: String,
        chunk: Chunk,
        chunkX: Int,
        chunkZ: Int
    ): List<AreaSpawnerCandidate> {
        debug(
            getConsoleMessage(
                "console.chunk_scanning",
                "world" to worldName,
                "chunk_x" to chunkX,
                "chunk_z" to chunkZ
            )
        )

        val spawners = chunk.tileEntities
            .asSequence()
            .filterIsInstance<CreatureSpawner>()
            .mapNotNull { spawner ->
                val type = spawner.spawnedType ?: return@mapNotNull null
                if (!isMonsterType(type)) return@mapNotNull null
                spawner to type
            }
            .toList()

        if (isDebugEnabled()) {
            spawners.forEach { (spawner, type) ->
                debug(
                    getConsoleMessage(
                        "console.spawner_scanned",
                        "mob" to formatEntityTypeForConsole(type),
                        "world" to worldName,
                        "chunk_x" to chunkX,
                        "chunk_z" to chunkZ,
                        "block_x" to spawner.block.x,
                        "block_y" to spawner.block.y,
                        "block_z" to spawner.block.z
                    )
                )
            }
        }

        return spawners.map { (spawner, type) ->
            AreaSpawnerCandidate(
                worldName = worldName,
                chunkX = chunkX,
                chunkZ = chunkZ,
                spawner = spawner,
                type = type
            )
        }
    }

    private fun resolveRemovalPercentage(type: EntityType): Int {
        return when (getRemovalMode()) {
            RemovalMode.GLOBAL -> getGlobalPercentage()
            RemovalMode.PER_MOB -> getMobPercentage(type)
        }.coerceIn(0, 100)
    }

    private fun shouldRemove(percentage: Int): Boolean {
        return ThreadLocalRandom.current().nextInt(100) < percentage
    }

    private fun removeSpawner(spawner: CreatureSpawner): Boolean {
        val block = spawner.block

        if (block.type != Material.SPAWNER) {
            return false
        }

        block.setType(Material.AIR, false)
        return true
    }

    private fun isMonsterType(type: EntityType): Boolean {
        val entityClass = type.entityClass ?: return false
        return type.isSpawnable && Monster::class.java.isAssignableFrom(entityClass)
    }

    private fun recordRemovalEntry(
        worldName: String,
        chunkX: Int,
        chunkZ: Int,
        type: EntityType,
        block: Block
    ) {
        val entry = RemovalLogEntry(
            worldName = worldName,
            mobType = type.name,
            chunkX = chunkX,
            chunkZ = chunkZ,
            blockX = block.x,
            blockY = block.y,
            blockZ = block.z,
            timestamp = System.currentTimeMillis()
        )

        synchronized(removalLogLock) {
            val key = normalizeWorldKey(worldName)
            val entries = removalLogs.getOrPut(key) { mutableListOf() }
            entries.add(entry)
        }
    }

    private fun reloadRemovalLogsFromFile() {
        synchronized(removalLogLock) {
            removalLogs.clear()

            val yaml = removalLogFile.yaml()
            val section = yaml.getConfigurationSection("worlds") ?: return

            section.getKeys(false).forEach { worldKey ->
                val entries = yaml.getMapList("worlds.$worldKey")
                    .mapNotNull { raw -> RemovalLogEntry.fromMap(raw) }
                    .toMutableList()

                if (entries.isNotEmpty()) {
                    removalLogs[normalizeWorldKey(worldKey)] = entries
                }
            }
        }
    }

    private fun saveRemovalLogs() {
        synchronized(removalLogLock) {
            val yaml = removalLogFile.yaml()
            yaml.set("worlds", null)
            yaml.createSection("worlds")

            removalLogs.forEach { (worldKey, entries) ->
                yaml.set("worlds.$worldKey", entries.map { it.toMap() })
            }

            removalLogFile.save()
        }
    }

    private fun removeWorldLogs(worldName: String) {
        val key = normalizeWorldKey(worldName)

        synchronized(removalLogLock) {
            if (removalLogs.remove(key) != null) {
                saveRemovalLogs()
            }
        }
    }

    private fun normalizeWorldKey(worldName: String): String {
        return worldName.trim().lowercase()
    }

    private fun clearDisabledWorld(worldName: String) {
        val normalized = worldName.trim()
        if (normalized.isBlank()) return

        val disabledWorlds = getDisabledWorlds().toMutableList()
        val updated = disabledWorlds.filterNot { it.equals(normalized, true) }

        if (updated != disabledWorlds) {
            config.set("scan.disabled-worlds", updated).saveAsync()
        }
    }

    private fun normalizeConfig(save: Boolean = true) {
        val yaml = config.get()
        var changed = false

        if (!yaml.contains("debug")) {
            yaml.set("debug", false)
            changed = true
        }

        if (!yaml.contains("verbose")) {
            yaml.set("verbose", true)
            changed = true
        }

        if (!yaml.contains("scan")) {
            yaml.createSection("scan")
            changed = true
        }

        if (!yaml.contains("scan.mode")) {
            yaml.set("scan.mode", RemovalMode.GLOBAL.name)
            changed = true
        }

        if (!yaml.contains("scan.global-percentage")) {
            yaml.set("scan.global-percentage", 0)
            changed = true
        }

        if (!yaml.contains("scan.chunk-area")) {
            yaml.set("scan.chunk-area", 1)
            changed = true
        } else {
            val current = yaml.getInt("scan.chunk-area").coerceIn(1, 4)
            if (current != yaml.getInt("scan.chunk-area")) {
                yaml.set("scan.chunk-area", current)
                changed = true
            }
        }

        if (!yaml.contains("scan.removals-per-area")) {
            yaml.set("scan.removals-per-area", 1)
            changed = true
        } else {
            val current = yaml.getInt("scan.removals-per-area").coerceIn(1, 64)
            if (current != yaml.getInt("scan.removals-per-area")) {
                yaml.set("scan.removals-per-area", current)
                changed = true
            }
        }

        if (!yaml.contains("scan.chunks-per-tick")) {
            yaml.set("scan.chunks-per-tick", 4)
            changed = true
        }

        if (!yaml.contains("input.timeout-seconds")) {
            yaml.set("input.timeout-seconds", 30)
            changed = true
        } else {
            val current = yaml.getInt("input.timeout-seconds").coerceIn(5, 300)
            if (current != yaml.getInt("input.timeout-seconds")) {
                yaml.set("input.timeout-seconds", current)
                changed = true
            }
        }

        val worlds = yaml.getStringList("scan.worlds")
        val normalizedWorlds = worlds
            .mapNotNull { it.trim().takeIf { value -> value.isNotEmpty() } }
            .distinctBy { it.lowercase() }

        if (normalizedWorlds != worlds) {
            yaml.set("scan.worlds", normalizedWorlds)
            changed = true
        }

        if (!yaml.contains("scan.disabled-worlds")) {
            yaml.set("scan.disabled-worlds", emptyList<String>())
            changed = true
        } else {
            val disabledWorlds = yaml.getStringList("scan.disabled-worlds")
            val normalizedDisabledWorlds = disabledWorlds
                .mapNotNull { it.trim().takeIf { value -> value.isNotEmpty() } }
                .distinctBy { it.lowercase() }
                .filter { world -> normalizedWorlds.any { it.equals(world, true) } }

            if (normalizedDisabledWorlds != disabledWorlds) {
                yaml.set("scan.disabled-worlds", normalizedDisabledWorlds)
                changed = true
            }
        }

        val legacyMobPercentages = yaml.getConfigurationSection("input.mob-percentages")
        if (legacyMobPercentages != null) {
            if (!yaml.contains("scan.mob-percentages")) {
                yaml.createSection("scan.mob-percentages")
                changed = true
            }

            legacyMobPercentages.getKeys(false).forEach { key ->
                val legacyValue = legacyMobPercentages.getInt(key, 0).coerceIn(0, 100)
                val path = "scan.mob-percentages.$key"

                if (!yaml.contains(path)) {
                    yaml.set(path, legacyValue)
                    changed = true
                }
            }

            yaml.set("input.mob-percentages", null)
            changed = true
        }

        if (!yaml.contains("scan.mob-percentages")) {
            yaml.createSection("scan.mob-percentages")
            changed = true
        }

        monsterTypesCache.forEach { type ->
            val path = "scan.mob-percentages.${type.name}"

            if (!yaml.contains(path)) {
                yaml.set(path, 0)
                changed = true
            } else {
                val current = yaml.getInt(path).coerceIn(0, 100)
                if (current != yaml.getInt(path)) {
                    yaml.set(path, current)
                    changed = true
                }
            }
        }

        if (changed && save) {
            config.save()
        }
    }

    private fun notifyMenus() {
        SmartInventorySyncRegistry.refresh(plugin, "modules")
        SmartInventorySyncRegistry.refresh(plugin, "module:$moduleId")
    }

    private fun getInputTimeoutTicks(): Long {
        return config.get().getInt("input.timeout-seconds", 30).coerceIn(5, 300) * 20L
    }

    private fun isCancelKeyword(input: String): Boolean {
        return when (input.lowercase()) {
            "cancel", "cancelar", "sair", "exit", "quit", "stop" -> true
            else -> false
        }
    }

    private fun debug(message: String) {
        if (isDebugEnabled()) {
            plugin.logger.info("[DEBUG] [$logPrefix] $message")
        }
    }

    private fun warn(message: String) {
        plugin.logger.warning("[$logPrefix] $message")
    }

    private fun warnRemovalSummary(
        worldName: String,
        chunkX: Int,
        chunkZ: Int,
        type: EntityType,
        originalCount: Int,
        removedCount: Int,
        keptCount: Int,
        locations: String
    ) {
        warn(
            getConsoleMessage(
                "console.spawner_removed",
                "mob" to formatEntityTypeForConsole(type),
                "world" to worldName,
                "chunk_x" to chunkX,
                "chunk_z" to chunkZ,
                "old" to originalCount,
                "removed" to removedCount,
                "kept" to keptCount,
                "locations" to locations
            )
        )
    }

    private fun formatEntityTypeForConsole(type: EntityType): String {
        val translated = getConsoleMessage("entity_types.${type.name.lowercase()}")

        return if (translated.contains("Missing:")) {
            formatEntityType(type)
        } else {
            translated
        }
    }

    private fun formatBlockLocation(block: org.bukkit.block.Block): String {
        return "(${block.x}, ${block.y}, ${block.z})"
    }

    private fun error(message: String) {
        plugin.logger.severe("[$logPrefix] $message")
    }
}
