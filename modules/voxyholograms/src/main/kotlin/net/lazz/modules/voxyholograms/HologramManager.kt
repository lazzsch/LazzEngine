package net.lazz.modules.voxyholograms

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.event.PacketListener
import com.github.retrooper.packetevents.event.PacketListenerCommon
import com.github.retrooper.packetevents.event.PacketListenerPriority
import net.lazz.core.Core
import net.lazz.core.services.log.ServiceLogger
import net.lazz.core.services.module.api.ModuleCallable
import net.lazz.core.services.module.api.ModuleApiProvider
import net.lazz.core.services.module.api.ReflectAPI
import net.lazz.core.services.module.api.moduleApiKey
import net.lazz.core.services.module.api.annotation.ModuleAPI
import net.lazz.core.services.module.service.ModuleService
import net.lazz.core.services.task.TaskService
import net.lazz.core.services.user.UserService
import net.lazz.modules.voxyholograms.hologram.Hologram
import net.lazz.modules.voxyholograms.hologram.HologramLoader
import net.lazz.modules.voxyholograms.animation.Animations
import net.lazz.modules.voxyholograms.line.Line
import net.lazz.modules.voxyholograms.packet.PacketImpl
import org.bukkit.Bukkit
import org.bukkit.ChatColor
import org.bukkit.Material
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerRespawnEvent
import org.bukkit.inventory.ItemStack
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@ModuleAPI("voxyholograms")
class HologramManager(
    val plugin: Core,
    private val taskService: TaskService,
    private val userService: UserService
) : Listener, ModuleService, ModuleCallable, ModuleApiProvider<HologramManager> {

    companion object {
        val KEY = moduleApiKey<HologramManager>("voxyholograms")
    }

    override val apiKey = KEY

    val packetImpl = PacketImpl.PacketEvents.impl

    // Lifecycle and shared state.
    private val logger = ServiceLogger(plugin.logService, "HologramManager")
    private val started = AtomicBoolean(false)
    private val visibilityPlanningRunning = AtomicBoolean(false)

    // Hologram storage.
    private val globalHolograms = ConcurrentHashMap<UUID, Hologram>()
    private val privateHolograms = ConcurrentHashMap<UUID, ConcurrentHashMap<UUID, Hologram>>()
    val placeholders = ConcurrentHashMap<String, (Player) -> String>()

    private lateinit var packetListenerHandle: PacketListenerCommon

    // Visibility scheduling.
    private val visibilityTaskName = "voxyholograms-visibility"
    private val visibilityPlanTaskName = "voxyholograms-visibility-plan"
    private val visibilityApplyTaskName = "voxyholograms-visibility-apply"
    private val visibilitySeedInterval = 1.seconds
    private val visibilityPlanInterval = 100.milliseconds
    private val visibilityPlanBatchSize = 32
    private val visibilityApplyBatchSize = 64
    private val visibilityRefreshQueue = ConcurrentLinkedQueue<UUID>()
    private val visibilityRefreshQueued = ConcurrentHashMap.newKeySet<UUID>()
    private val visibilityDecisionQueue = ConcurrentLinkedQueue<String>()
    private val visibilityDecisionQueued = ConcurrentHashMap.newKeySet<String>()
    private val visibilityDecisionByKey = ConcurrentHashMap<String, VisibilityDecision>()
    private val visibilityDesiredState = ConcurrentHashMap<String, Boolean>()

    companion object {
        const val DEFAULT_SPAWN_DISTANCE = 10.0
        const val DEFAULT_DESPAWN_DISTANCE = 10.0
        const val DEFAULT_HOLOGRAM_OFFSET = 2.2
    }

    private data class VisibilityDistances(
        val spawn: Double,
        val despawn: Double
    )

    private data class VisibilityPlayerSnapshot(
        val uuid: UUID,
        val name: String,
        val worldName: String?,
        val x: Double,
        val y: Double,
        val z: Double,
        val loaded: Boolean
    )

    private data class VisibilityHologramSnapshot(
        val id: UUID,
        val worldName: String?,
        val x: Double,
        val y: Double,
        val z: Double,
        val spawnDistance: Double,
        val despawnDistance: Double
    )

    private data class VisibilityPlanContext(
        val players: List<VisibilityPlayerSnapshot>,
        val holograms: List<VisibilityHologramSnapshot>
    )

    private data class VisibilityDecision(
        val hologramId: UUID,
        val playerUuid: UUID,
        val playerName: String,
        val visible: Boolean,
        val distance: Double,
        val reason: String
    )

    private fun <T> callSyncResult(block: () -> T): T {
        if (Bukkit.isPrimaryThread()) {
            return block()
        }

        val future = CompletableFuture<T>()
        plugin.server.scheduler.runTask(plugin, Runnable {
            try {
                future.complete(block())
            } catch (ex: Throwable) {
                future.completeExceptionally(ex)
            }
        })
        return future.join()
    }

    private fun normalizeDistances(spawnDistance: Double, despawnDistance: Double): VisibilityDistances {
        val spawn = spawnDistance.coerceAtLeast(0.0)
        val despawn = despawnDistance.coerceAtLeast(spawn)
        return VisibilityDistances(spawn = spawn, despawn = despawn)
    }

    private fun ensureStarted() {
        check(started.get()) {
            "VoxyHolograms is not started. Make sure PacketEvents is installed and the module is enabled."
        }
    }

    private fun allHolograms(): List<Hologram> {
        val globals = globalHolograms.values.toList()
        val privates = privateHolograms.values.flatMap { it.values.toList() }
        return globals + privates
    }

    private fun hologramsFor(playerId: UUID): List<Hologram> {
        return globalHolograms.values.toList() + (privateHolograms[playerId]?.values?.toList().orEmpty())
    }

    private fun registerGlobal(hologram: Hologram) {
        globalHolograms[hologram.id] = hologram
    }

    private fun registerPrivate(playerId: UUID, hologram: Hologram) {
        privateHolograms
            .computeIfAbsent(playerId) { ConcurrentHashMap() }[hologram.id] = hologram
    }

    private fun createHologram(
        location: Location,
        spawnDistance: Double,
        despawnDistance: Double,
        builder: Hologram.() -> Unit
    ): Hologram {
        val hologram = object : Hologram(
            location = location.clone(),
            spawnDistance = spawnDistance,
            despawnDistance = despawnDistance
        ) {
            override fun loader(): HologramLoader = HologramLoader.TEXT_BLOCK_STANDARD

            init {
                apply(builder)
                build()
            }
        }

        if (hologram.lines.isEmpty()) {
            throw IllegalStateException("Tried to register an empty hologram.")
        }

        return hologram
    }

    private fun visibilityKey(hologramId: UUID, playerUuid: UUID): String {
        return "$hologramId|$playerUuid"
    }

    private fun requestVisibilityRefresh(id: UUID, reason: String, log: Boolean = true) {
        if (visibilityRefreshQueued.add(id)) {
            visibilityRefreshQueue.offer(id)
            if (log) {
                logger.debug("Queued hologram '$id' for visibility refresh ($reason). Pending=${visibilityRefreshQueue.size}")
            }
        } else if (log) {
            logger.debug("Hologram '$id' already queued for visibility refresh ($reason).")
        }
    }

    private fun requestFullVisibilityRefresh(reason: String, log: Boolean = true) {
        val ids = allHolograms().map { it.id }
        if (ids.isEmpty()) {
            if (log) {
                logger.debug("Skipping full visibility refresh ($reason): no holograms registered.")
            }
            return
        }

        ids.forEach { requestVisibilityRefresh(it, reason, log = false) }

        if (log) {
            logger.debug(
                "Queued full visibility refresh ($reason) for ${ids.size} hologram(s). Pending=${visibilityRefreshQueue.size}"
            )
        }
    }

    private fun drainVisibilityRefreshBatch(limit: Int): List<UUID> {
        val batch = mutableListOf<UUID>()

        repeat(limit) {
            val id = visibilityRefreshQueue.poll() ?: return@repeat
            visibilityRefreshQueued.remove(id)
            batch.add(id)
        }

        return batch
    }

    private fun queueVisibilityDecision(decision: VisibilityDecision) {
        val key = visibilityKey(decision.hologramId, decision.playerUuid)
        val previous = visibilityDesiredState.put(key, decision.visible)

        if (previous == decision.visible) {
            return
        }

        visibilityDecisionByKey[key] = decision
        if (visibilityDecisionQueued.add(key)) {
            visibilityDecisionQueue.offer(key)
        }
    }

    private fun drainVisibilityDecisionBatch(limit: Int): List<VisibilityDecision> {
        val batch = mutableListOf<VisibilityDecision>()

        repeat(limit) {
            val key = visibilityDecisionQueue.poll() ?: return@repeat
            visibilityDecisionQueued.remove(key)
            val decision = visibilityDecisionByKey.remove(key) ?: return@repeat
            batch.add(decision)
        }

        return batch
    }

    private fun clearPendingVisibilityForHologram(id: UUID) {
        val key = id.toString()
        val prefix = "$key|"

        visibilityRefreshQueue.removeIf { it == id }
        visibilityRefreshQueued.remove(id)
        visibilityDecisionQueue.removeIf { it.startsWith(prefix) }
        visibilityDecisionQueued.removeIf { it.startsWith(prefix) }
        visibilityDecisionByKey.keys.removeIf { it.startsWith(prefix) }
        visibilityDesiredState.keys.removeIf { it.startsWith(prefix) }
    }

    private fun clearPendingVisibilityForPlayer(playerUuid: UUID) {
        val suffix = "|$playerUuid"

        visibilityDecisionQueue.removeIf { it.endsWith(suffix) }
        visibilityDecisionQueued.removeIf { it.endsWith(suffix) }
        visibilityDecisionByKey.keys.removeIf { it.endsWith(suffix) }
        visibilityDesiredState.keys.removeIf { it.endsWith(suffix) }
    }

    private fun captureVisibilityPlanContext(batchIds: List<UUID>): VisibilityPlanContext {
        val players = Bukkit.getOnlinePlayers().map { player ->
            val location = player.location
            VisibilityPlayerSnapshot(
                uuid = player.uniqueId,
                name = player.name,
                worldName = location.world?.name,
                x = location.x,
                y = location.y,
                z = location.z,
                loaded = userService.getLoaded(player.uniqueId)?.loaded == true
            )
        }

        val holograms = batchIds.mapNotNull { id ->
            val hologram = get(id.toString()) ?: return@mapNotNull null
            val location = hologram.location
            VisibilityHologramSnapshot(
                id = hologram.id,
                worldName = location.world?.name,
                x = location.x,
                y = location.y,
                z = location.z,
                spawnDistance = hologram.spawnDistance,
                despawnDistance = hologram.despawnDistance
            )
        }

        return VisibilityPlanContext(players = players, holograms = holograms)
    }

    private fun evaluateVisibilityDecision(
        hologram: VisibilityHologramSnapshot,
        player: VisibilityPlayerSnapshot
    ): VisibilityDecision? {
        if (!player.loaded) {
            return VisibilityDecision(
                hologramId = hologram.id,
                playerUuid = player.uuid,
                playerName = player.name,
                visible = false,
                distance = 0.0,
                reason = "user not loaded"
            )
        }

        if (player.worldName == null || hologram.worldName == null || player.worldName != hologram.worldName) {
            return VisibilityDecision(
                hologramId = hologram.id,
                playerUuid = player.uuid,
                playerName = player.name,
                visible = false,
                distance = 0.0,
                reason = "different world"
            )
        }

        val dx = player.x - hologram.x
        val dy = player.y - hologram.y
        val dz = player.z - hologram.z
        val distanceSquared = dx * dx + dy * dy + dz * dz
        val distance = kotlin.math.sqrt(distanceSquared)
        val spawnDistanceSquared = hologram.spawnDistance * hologram.spawnDistance
        val despawnDistanceSquared = hologram.despawnDistance * hologram.despawnDistance

        return when {
            distanceSquared <= spawnDistanceSquared -> {
                VisibilityDecision(
                    hologramId = hologram.id,
                    playerUuid = player.uuid,
                    playerName = player.name,
                    visible = true,
                    distance = distance,
                    reason = "inside spawn area"
                )
            }

            distanceSquared > despawnDistanceSquared -> {
                VisibilityDecision(
                    hologramId = hologram.id,
                    playerUuid = player.uuid,
                    playerName = player.name,
                    visible = false,
                    distance = distance,
                    reason = "outside despawn area"
                )
            }

            else -> null
        }
    }

    private fun planVisibilityBatch(batchIds: List<UUID>) {
        if (batchIds.isEmpty()) return

        val context = callSyncResult { captureVisibilityPlanContext(batchIds) }
        if (context.players.isEmpty() || context.holograms.isEmpty()) {
            return
        }

        var planned = 0

        context.holograms.forEach { hologram ->
            context.players.forEach { player ->
                evaluateVisibilityDecision(hologram, player)?.let { decision ->
                    queueVisibilityDecision(decision)
                    planned++
                }
            }
        }

        if (planned > 0) {
            logger.debug(
                "Planned $planned hologram visibility decision(s) for ${context.holograms.size} hologram(s) " +
                        "and ${context.players.size} player(s). Pending=${visibilityDecisionQueue.size}"
            )
        }
    }

    private fun drainVisibilityDecisions() {
        val batch = drainVisibilityDecisionBatch(visibilityApplyBatchSize)
        if (batch.isEmpty()) {
            return
        }

        batch.forEach { decision ->
            val hologram = get(decision.hologramId.toString()) ?: run {
                clearPendingVisibilityForHologram(decision.hologramId)
                return@forEach
            }

            val player = Bukkit.getPlayer(decision.playerUuid) ?: run {
                clearPendingVisibilityForPlayer(decision.playerUuid)
                return@forEach
            }

            val shown = hologram.isShownFor(player)

            if (decision.visible) {
                if (!shown) {
                    hologram.show(player)
                } else {
                    hologram.update(player)
                }
            } else if (shown) {
                hologram.hide(player)
            }
        }
    }

    private fun refreshVisibilityInternal() {
        requestFullVisibilityRefresh("manual sweep")
    }

    private fun refreshVisibilityInternal(hologram: Hologram) {
        requestVisibilityRefresh(hologram.id, "single hologram refresh")
    }

    private fun removeInternal(hologram: Hologram): Boolean {
        globalHolograms.remove(hologram.id)
        privateHolograms.values.forEach { it.remove(hologram.id) }
        clearPendingVisibilityForHologram(hologram.id)
        hologram.pvt.seeingPlayers.toList().forEach { player ->
            runCatching { hologram.hide(player) }
        }
        return true
    }

    private fun clearAllInternal() {
        allHolograms().forEach { hologram ->
            hologram.pvt.seeingPlayers.toList().forEach { player ->
                runCatching { hologram.hide(player) }
            }
        }
        globalHolograms.clear()
        privateHolograms.clear()
        visibilityRefreshQueue.clear()
        visibilityRefreshQueued.clear()
        visibilityDecisionQueue.clear()
        visibilityDecisionQueued.clear()
        visibilityDecisionByKey.clear()
        visibilityDesiredState.clear()
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    fun handleRespawn(event: PlayerRespawnEvent) {
        val player = event.player
        hologramsFor(player.uniqueId)
            .filter { it.isShownFor(player) }
            .forEach { it.hide(player) }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    fun handleQuit(event: PlayerQuitEvent) {
        val player = event.player
        hologramsFor(player.uniqueId)
            .filter { it.isShownFor(player) }
            .forEach { it.pvt.seeingPlayers.remove(player) }
        clearPendingVisibilityForPlayer(player.uniqueId)
    }

    override fun onLoad() {}

    override fun onEnable() {
        start()
    }

    override fun onDisable() {
        stop()
    }

    fun start() {
        if (!started.compareAndSet(false, true)) {
            return
        }

        if (!plugin.hasPacketEvents()) {
            started.set(false)
            logger.warn("PacketEvents is not available. VoxyHolograms will stay disabled.")
            return
        }

        Bukkit.getPluginManager().registerEvents(this, plugin)

        val packetListener = packetImpl as? PacketListener
        if (packetListener == null) {
            started.set(false)
            logger.error("Packet implementation does not expose a PacketListener.")
            HandlerList.unregisterAll(this)
            return
        }

        packetListenerHandle = packetListener.asAbstract(PacketListenerPriority.NORMAL)
        PacketEvents.getAPI().eventManager.registerListener(packetListenerHandle)

        taskService.runTimerAsync(visibilityTaskName, visibilitySeedInterval, profile = false) {
            requestFullVisibilityRefresh("periodic seed", log = false)
        }

        taskService.runTimerAsync(visibilityPlanTaskName, visibilityPlanInterval) {
            if (!visibilityPlanningRunning.compareAndSet(false, true)) {
                return@runTimerAsync
            }

            try {
                val batch = drainVisibilityRefreshBatch(visibilityPlanBatchSize)
                if (batch.isNotEmpty()) {
                    planVisibilityBatch(batch)
                }
            } finally {
                visibilityPlanningRunning.set(false)
            }
        }

        taskService.runTimerSync(
            name = visibilityApplyTaskName,
            delayTicks = 1L,
            periodTicks = 1L
        ) {
            drainVisibilityDecisions()
        }

        requestFullVisibilityRefresh("startup", log = false)
        logger.info("VoxyHolograms started")
    }

    fun stop() {
        if (!started.compareAndSet(true, false)) {
            return
        }

        taskService.cancel(visibilityTaskName)
        taskService.cancel(visibilityPlanTaskName)
        taskService.cancel(visibilityApplyTaskName)

        if (::packetListenerHandle.isInitialized) {
            runCatching {
                PacketEvents.getAPI().eventManager.unregisterListener(packetListenerHandle)
            }
        }

        HandlerList.unregisterAll(this)
        clearAllInternal()

        logger.info("VoxyHolograms stopped")
    }

    fun isStarted(): Boolean = started.get()

    fun exists(id: String): Boolean {
        val key = runCatching { UUID.fromString(id.trim()) }.getOrNull() ?: return false
        return globalHolograms.containsKey(key) || privateHolograms.values.any { it.containsKey(key) }
    }

    fun get(id: String): Hologram? {
        val key = runCatching { UUID.fromString(id.trim()) }.getOrNull() ?: return null
        return globalHolograms[key] ?: privateHolograms.values.firstNotNullOfOrNull { it[key] }
    }

    fun getGlobal(): List<Hologram> = globalHolograms.values.toList()

    fun getPrivate(playerId: UUID): List<Hologram> = privateHolograms[playerId]?.values?.toList().orEmpty()

    fun count(): Int {
        return globalHolograms.size + privateHolograms.values.sumOf { it.size }
    }

    fun getAnimationNames(): List<String> {
        return Animations.values().map { it.name }
    }

    fun clearPlayerHolograms(playerId: UUID) {
        privateHolograms.remove(playerId)?.keys?.forEach { clearPendingVisibilityForHologram(it) }
    }

    fun removeHologram(hologram: Hologram): Boolean = callSyncResult {
        removeInternal(hologram)
    }

    fun remove(id: String): Boolean = removeHologram(id)

    fun removeHologram(id: String): Boolean {
        ensureStarted()

        val hologram = get(id) ?: return false
        return callSyncResult { removeInternal(hologram) }
    }

    fun createGlobalHologram(location: Location, builder: Hologram.() -> Unit): Hologram {
        return createGlobalHologram(location, DEFAULT_SPAWN_DISTANCE, DEFAULT_DESPAWN_DISTANCE, builder)
    }

    fun createGlobalHologram(
        location: Location,
        spawnDistance: Double,
        despawnDistance: Double,
        builder: Hologram.() -> Unit
    ): Hologram {
        ensureStarted()

        return callSyncResult {
            val distances = normalizeDistances(spawnDistance, despawnDistance)
            val hologram = createHologram(
                location = location,
                spawnDistance = distances.spawn,
                despawnDistance = distances.despawn,
                builder = builder
            )

            registerGlobal(hologram)
            refreshVisibilityInternal(hologram)
            hologram
        }
    }

    fun createPrivateHologram(
        playerId: UUID,
        location: Location,
        builder: Hologram.() -> Unit
    ): Hologram {
        return createPrivateHologram(
            playerId = playerId,
            location = location,
            spawnDistance = DEFAULT_SPAWN_DISTANCE,
            despawnDistance = DEFAULT_DESPAWN_DISTANCE,
            builder = builder
        )
    }

    fun createPrivateHologram(
        playerId: UUID,
        location: Location,
        spawnDistance: Double,
        despawnDistance: Double,
        builder: Hologram.() -> Unit
    ): Hologram {
        ensureStarted()

        return callSyncResult {
            val distances = normalizeDistances(spawnDistance, despawnDistance)
            val hologram = createHologram(
                location = location,
                spawnDistance = distances.spawn,
                despawnDistance = distances.despawn,
                builder = builder
            )

            registerPrivate(playerId, hologram)
            refreshVisibilityInternal(hologram)
            hologram
        }
    }

    fun createGlobalLines(
        location: Location,
        lines: List<*>,
        spawnDistance: Double = DEFAULT_SPAWN_DISTANCE,
        despawnDistance: Double = DEFAULT_DESPAWN_DISTANCE,
        offsetY: Double = DEFAULT_HOLOGRAM_OFFSET
    ): String {
        val hologram = createGlobalHologram(
            location.clone().add(0.0, offsetY, 0.0),
            spawnDistance,
            despawnDistance
        ) {
            lines.forEach { ConfiguredLineParser.appendConfiguredLine(this, it) }
        }

        return hologram.id.toString()
    }

    fun createPrivateLines(
        playerId: UUID,
        location: Location,
        lines: List<*>,
        spawnDistance: Double = DEFAULT_SPAWN_DISTANCE,
        despawnDistance: Double = DEFAULT_DESPAWN_DISTANCE,
        offsetY: Double = DEFAULT_HOLOGRAM_OFFSET
    ): String {
        val hologram = createPrivateHologram(
            playerId = playerId,
            location = location.clone().add(0.0, offsetY, 0.0),
            spawnDistance = spawnDistance,
            despawnDistance = despawnDistance
        ) {
            lines.forEach { ConfiguredLineParser.appendConfiguredLine(this, it) }
        }

        return hologram.id.toString()
    }

    fun getLines(id: String): List<Line<*>> {
        ensureStarted()

        return callSyncResult {
            val hologram = get(id) ?: return@callSyncResult emptyList()
            hologram.lines.toList()
        }
    }

    fun getLine(id: String, index: Int): Line<*>? {
        ensureStarted()

        return callSyncResult {
            val hologram = get(id) ?: return@callSyncResult null
            hologram.getLine(index)
        }
    }

    fun getLineCount(id: String): Int {
        ensureStarted()

        return callSyncResult {
            val hologram = get(id) ?: return@callSyncResult 0
            hologram.lines.size
        }
    }

    fun moveLine(id: String, fromIndex: Int, toIndex: Int): Boolean {
        ensureStarted()

        return callSyncResult {
            val hologram = get(id) ?: return@callSyncResult false
            moveLineInternal(hologram, fromIndex, toIndex)
        }
    }

    fun swapLines(id: String, firstIndex: Int, secondIndex: Int): Boolean {
        ensureStarted()

        return callSyncResult {
            val hologram = get(id) ?: return@callSyncResult false
            swapLinesInternal(hologram, firstIndex, secondIndex)
        }
    }

    fun setLineSpacing(id: String, index: Int, spacing: Double): Boolean {
        ensureStarted()

        return callSyncResult {
            val hologram = get(id) ?: return@callSyncResult false
            val line = hologram.lines.getOrNull(index) as? net.lazz.modules.voxyholograms.line.LineImpl<*>
                ?: return@callSyncResult false

            line.spacing = spacing
            relayoutInternal(hologram)
            true
        }
    }

    fun refreshLayout(id: String): Boolean {
        ensureStarted()

        return callSyncResult {
            val hologram = get(id) ?: return@callSyncResult false
            relayoutInternal(hologram)
            true
        }
    }

    fun show(id: String, player: Player): Boolean {
        ensureStarted()

        return callSyncResult {
            val hologram = get(id) ?: return@callSyncResult false
            if (!hologram.isShownFor(player)) {
                hologram.show(player)
            }
            true
        }
    }

    fun hide(id: String, player: Player): Boolean {
        ensureStarted()

        return callSyncResult {
            val hologram = get(id) ?: return@callSyncResult false
            if (hologram.isShownFor(player)) {
                hologram.hide(player)
            }
            true
        }
    }

    fun teleport(id: String, location: Location): Boolean {
        ensureStarted()

        return callSyncResult {
            val hologram = get(id) ?: return@callSyncResult false
            hologram.teleport(location)
            true
        }
    }

    fun setVisibilityDistances(id: String, spawnDistance: Double, despawnDistance: Double): Boolean {
        ensureStarted()

        return callSyncResult {
            val hologram = get(id) ?: return@callSyncResult false

            val spawn = spawnDistance.coerceAtLeast(0.0)
            val despawn = despawnDistance.coerceAtLeast(spawn)

            hologram.spawnDistance = spawn
            hologram.despawnDistance = despawn

            refreshVisibilityInternal(hologram)
            true
        }
    }

    fun refreshVisibility(): Int {
        ensureStarted()

        return callSyncResult {
            refreshVisibilityInternal()
            allHolograms().size
        }
    }

    fun refreshVisibility(id: String): Boolean {
        ensureStarted()

        return callSyncResult {
            val hologram = get(id) ?: return@callSyncResult false
            refreshVisibilityInternal(hologram)
            true
        }
    }

    fun renderText(player: Player, input: String): String {
        val translated = ChatColor.translateAlternateColorCodes('&', input)
        return translated.replace(Regex("\\{([^}]+)}")) { match ->
            val key = match.groupValues[1].trim().lowercase(Locale.ROOT)
            placeholders[key]?.invoke(player).orEmpty()
        }
    }

    fun registerPlaceholder(placeholder: String, replacer: (Player) -> String) {
        val key = placeholder.trim().lowercase(Locale.ROOT)
        if (key.isBlank()) return
        placeholders[key] = replacer
        logger.info("[VoxyHolograms] Placeholder registered: $key (total=${placeholders.size})")
    }

    fun findLineByEntityId(entityId: Int): Line<*>? {
        return allHolograms()
            .asSequence()
            .flatMap { it.lines.asSequence() }
            .firstOrNull { it.entityID == entityId }
    }

    // ModuleCallable bridge.
    override fun call(method: String, vararg args: Any?): Any? {
        return when (method) {
            "isStarted" -> isStarted()
            "createGlobalLines" -> dispatchCreateGlobalLines(args)
            "createPrivateLines" -> dispatchCreatePrivateLines(args)
            "remove" -> dispatchRemove(args)
            "removeHologram" -> dispatchRemove(args)
            "show" -> dispatchShow(args)
            "hide" -> dispatchHide(args)
            "teleport" -> dispatchTeleport(args)
            "setVisibilityDistances" -> dispatchSetVisibilityDistances(args)
            "refreshVisibility" -> dispatchRefreshVisibility(args)
            "refreshLayout" -> dispatchRefreshLayout(args)
            "moveLine" -> dispatchMoveLine(args)
            "swapLines" -> dispatchSwapLines(args)
            "setLineSpacing" -> dispatchSetLineSpacing(args)
            "getLines" -> dispatchGetLines(args)
            "getLine" -> dispatchGetLine(args)
            "getLineCount" -> dispatchGetLineCount(args)
            "renderText" -> dispatchRenderText(args)
            "findLineByEntityId" -> dispatchFindLineByEntityId(args)
            "exists" -> dispatchExists(args)
            "get" -> dispatchGet(args)
            "count" -> count()
            "getGlobal" -> getGlobal()
            "getPrivate" -> dispatchGetPrivate(args)
            "clearPlayerHolograms" -> dispatchClearPlayerHolograms(args)
            "getAnimationNames" -> getAnimationNames()
            else -> ReflectAPI(this).call(method, *args)
        }
    }

    private fun toInt(value: Any?): Int {
        return when (value) {
            is Number -> value.toInt()
            is String -> value.trim().toInt()
            else -> error("Expected an integer value, got ${value?.javaClass?.name ?: "null"}")
        }
    }

    private fun dispatchRefreshLayout(args: Array<out Any?>): Any? {
        require(args.size == 1) {
            "refreshLayout expects id"
        }

        return refreshLayout(args[0] as String)
    }

    private fun dispatchMoveLine(args: Array<out Any?>): Any? {
        require(args.size == 3) {
            "moveLine expects id, fromIndex and toIndex"
        }

        return moveLine(
            args[0] as String,
            toInt(args[1]),
            toInt(args[2])
        )
    }

    private fun dispatchSwapLines(args: Array<out Any?>): Any? {
        require(args.size == 3) {
            "swapLines expects id, firstIndex and secondIndex"
        }

        return swapLines(
            args[0] as String,
            toInt(args[1]),
            toInt(args[2])
        )
    }

    private fun dispatchSetLineSpacing(args: Array<out Any?>): Any? {
        require(args.size == 3) {
            "setLineSpacing expects id, index and spacing"
        }

        return setLineSpacing(
            args[0] as String,
            toInt(args[1]),
            toDouble(args[2])
        )
    }

    private fun dispatchGetLines(args: Array<out Any?>): Any? {
        require(args.size == 1) {
            "getLines expects id"
        }

        return getLines(args[0] as String)
    }

    private fun dispatchGetLine(args: Array<out Any?>): Any? {
        require(args.size == 2) {
            "getLine expects id and index"
        }

        return getLine(
            args[0] as String,
            toInt(args[1])
        )
    }

    private fun dispatchGetLineCount(args: Array<out Any?>): Any? {
        require(args.size == 1) {
            "getLineCount expects id"
        }

        return getLineCount(args[0] as String)
    }

    private fun toDouble(value: Any?): Double {
        return when (value) {
            is Number -> value.toDouble()
            else -> error("Expected a numeric value, got ${value?.javaClass?.name ?: "null"}")
        }
    }

    private fun toUuid(value: Any?): UUID {
        return when (value) {
            is UUID -> value
            is String -> UUID.fromString(value.trim())
            else -> error("Expected a UUID or UUID string, got ${value?.javaClass?.name ?: "null"}")
        }
    }

    private fun dispatchCreateGlobalLines(args: Array<out Any?>): Any? {
        return when (args.size) {
            2 -> {
                createGlobalLines(
                    args[0] as Location,
                    args[1] as List<*>
                )
            }

            3 -> {
                createGlobalLines(
                    args[0] as Location,
                    args[1] as List<*>,
                    toDouble(args[2])
                )
            }

            4 -> {
                createGlobalLines(
                    args[0] as Location,
                    args[1] as List<*>,
                    toDouble(args[2]),
                    toDouble(args[3])
                )
            }

            5 -> {
                createGlobalLines(
                    args[0] as Location,
                    args[1] as List<*>,
                    toDouble(args[2]),
                    toDouble(args[3]),
                    toDouble(args[4])
                )
            }

            else -> {
                null
            }
        }
    }

    private fun dispatchCreatePrivateLines(args: Array<out Any?>): Any? {
        return when (args.size) {
            3 -> {
                createPrivateLines(
                    toUuid(args[0]),
                    args[1] as Location,
                    args[2] as List<*>
                )
            }

            4 -> {
                createPrivateLines(
                    toUuid(args[0]),
                    args[1] as Location,
                    args[2] as List<*>,
                    toDouble(args[3])
                )
            }

            5 -> {
                createPrivateLines(
                    toUuid(args[0]),
                    args[1] as Location,
                    args[2] as List<*>,
                    toDouble(args[3]),
                    toDouble(args[4])
                )
            }

            6 -> {
                createPrivateLines(
                    toUuid(args[0]),
                    args[1] as Location,
                    args[2] as List<*>,
                    toDouble(args[3]),
                    toDouble(args[4]),
                    toDouble(args[5])
                )
            }

            else -> {
                null
            }
        }
    }

    private fun moveLineInternal(hologram: Hologram, fromIndex: Int, toIndex: Int): Boolean {
        val lines = hologram.lines
        if (fromIndex !in lines.indices) return false
        if (toIndex !in lines.indices) return false
        if (fromIndex == toIndex) return true

        val moved = lines.removeAt(fromIndex)
        lines.add(toIndex, moved)

        relayoutInternal(hologram)
        return true
    }

    private fun swapLinesInternal(hologram: Hologram, firstIndex: Int, secondIndex: Int): Boolean {
        val lines = hologram.lines
        if (firstIndex !in lines.indices) return false
        if (secondIndex !in lines.indices) return false
        if (firstIndex == secondIndex) return true

        val first = lines[firstIndex]
        val second = lines[secondIndex]

        lines[firstIndex] = second
        lines[secondIndex] = first

        relayoutInternal(hologram)
        return true
    }

    private fun relayoutInternal(hologram: Hologram) {
        hologram.loader().load(hologram)

        hologram.pvt.seeingPlayers.toList().forEach { player ->
            hologram.lines.forEach { line ->
                (line as? net.lazz.modules.voxyholograms.line.LineImpl<*>)?.teleport(player)
            }
            hologram.update(player)
        }

        refreshVisibilityInternal(hologram)
    }

    private fun dispatchRemove(args: Array<out Any?>): Any? {
        require(args.size == 1) {
            "remove expects id"
        }

        return remove(args[0] as String)
    }

    private fun dispatchShow(args: Array<out Any?>): Any? {
        require(args.size == 2) {
            "show expects id and player"
        }

        return show(args[0] as String, args[1] as Player)
    }

    private fun dispatchHide(args: Array<out Any?>): Any? {
        require(args.size == 2) {
            "hide expects id and player"
        }

        return hide(args[0] as String, args[1] as Player)
    }

    private fun dispatchTeleport(args: Array<out Any?>): Any? {
        require(args.size == 2) {
            "teleport expects id and location"
        }

        return teleport(args[0] as String, args[1] as Location)
    }

    private fun dispatchSetVisibilityDistances(args: Array<out Any?>): Any? {
        require(args.size == 3) {
            "setVisibilityDistances expects id, spawnDistance and despawnDistance"
        }

        return setVisibilityDistances(
            args[0] as String,
            toDouble(args[1]),
            toDouble(args[2])
        )
    }

    private fun dispatchRefreshVisibility(args: Array<out Any?>): Any? {
        return when (args.size) {
            0 -> refreshVisibility()
            1 -> refreshVisibility(args[0] as String)
            else -> null
        }
    }

    private fun dispatchRenderText(args: Array<out Any?>): Any? {
        require(args.size == 2) {
            "renderText expects player and input"
        }

        return renderText(args[0] as Player, args[1] as String)
    }

    private fun dispatchFindLineByEntityId(args: Array<out Any?>): Any? {
        require(args.size == 1) {
            "findLineByEntityId expects entityId"
        }

        return findLineByEntityId((args[0] as Number).toInt())
    }

    private fun dispatchExists(args: Array<out Any?>): Any? {
        require(args.size == 1) {
            "exists expects id"
        }

        return exists(args[0] as String)
    }

    private fun dispatchGet(args: Array<out Any?>): Any? {
        require(args.size == 1) {
            "get expects id"
        }

        return get(args[0] as String)
    }

    private fun dispatchGetPrivate(args: Array<out Any?>): Any? {
        require(args.size == 1) {
            "getPrivate expects playerId"
        }

        return getPrivate(toUuid(args[0]))
    }

    private fun dispatchClearPlayerHolograms(args: Array<out Any?>): Any? {
        require(args.size == 1) {
            "clearPlayerHolograms expects playerId"
        }

        clearPlayerHolograms(toUuid(args[0]))
        return null
    }
}

private object ConfiguredLineParser {

    fun appendConfiguredLine(hologram: Hologram, raw: Any?) {
        when (raw) {
            null -> return
            is String -> hologram.text(raw)
            is Map<*, *> -> appendConfiguredMapLine(hologram, raw)
            else -> hologram.text(raw.toString())
        }
    }

    private fun appendConfiguredMapLine(hologram: Hologram, raw: Map<*, *>) {
        val type = raw.stringValue("type", "kind", "lineType")?.lowercase(Locale.ROOT) ?: "text"
        val spacing = raw.numberValue("spacing", "lineSpacing", "offset", "gap")?.toDouble() ?: 0.0

        when (type) {
            "text" -> {
                val text = raw.stringValue("text", "value", "content", "line") ?: return
                hologram.text(text, spacing = spacing)
            }

            "item" -> {
                val animation = raw.stringValue("animation", "anim", "effect")
                    ?.let { parseAnimation(it) }
                hologram.item(
                    buildItemStack(raw, Material.PAPER),
                    animation = animation,
                    spacing = spacing
                )
            }

            "block" -> {
                val text = raw.stringValue("text", "value", "content", "line")
                val animation = raw.stringValue("animation", "anim", "effect")
                    ?.let { parseAnimation(it) }
                hologram.block(
                    item = buildItemStack(raw, Material.STONE),
                    small = raw.booleanValue("small"),
                    text = text,
                    animation = animation,
                    spacing = spacing
                )
            }

            else -> {
                val text = raw.stringValue("text", "value", "content", "line") ?: raw.toString()
                hologram.text(text, spacing = spacing)
            }
        }
    }

    private fun buildItemStack(raw: Map<*, *>, fallback: Material): ItemStack {
        val materialName = raw.stringValue("material", "materialName", "itemMaterial", "blockMaterial", "id")
        val material = materialName
            ?.let { Material.getMaterial(it.trim().uppercase(Locale.ROOT)) }
            ?.takeIf { it != Material.AIR }
            ?: fallback

        return ItemStack(material)
    }

    private fun parseAnimation(value: String): Animations? {
        val normalized = value.trim()
            .takeIf { it.isNotEmpty() }
            ?: return null

        return runCatching {
            Animations.valueOf(
                normalized
                    .replace(Regex("[\\s-]+"), "_")
                    .uppercase(Locale.ROOT)
            )
        }.getOrNull()
    }

    private fun Map<*, *>.stringValue(vararg keys: String): String? {
        for (key in keys) {
            val value = this[key] ?: continue
            val text = value.toString().trim()
            if (text.isNotEmpty()) return text
        }
        return null
    }

    private fun Map<*, *>.numberValue(vararg keys: String): Number? {
        for (key in keys) {
            val value = this[key] ?: continue
            when (value) {
                is Number -> return value
                else -> value.toString().toDoubleOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun Map<*, *>.booleanValue(vararg keys: String): Boolean {
        for (key in keys) {
            val value = this[key] ?: continue
            return when (value) {
                is Boolean -> value
                else -> value.toString().trim().toBooleanStrictOrNull()
                    ?: value.toString().trim().equals("yes", true)
            }
        }
        return false
    }
}
