package net.lazz.core.services.restart

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import net.lazz.core.Core
import net.lazz.core.annotation.DependsOn
import net.lazz.core.annotation.OnDisable
import net.lazz.core.annotation.OnEnable
import net.lazz.core.annotation.OnLoad
import net.lazz.core.annotation.Service
import net.lazz.core.services.file.FileObject
import net.lazz.core.services.file.FileService
import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.language.LanguageService
import net.lazz.core.services.log.ServiceLogger
import net.lazz.core.services.restart.command.RestartCommand
import net.lazz.core.services.smartiventory.SmartInventorySyncRegistry
import net.lazz.core.services.task.TaskService
import net.lazz.core.services.user.UserService
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.Registry
import org.bukkit.Sound
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.seconds

@Service
@DependsOn(FileService::class, LanguageService::class, TaskService::class)
class RestartService(
    val plugin: Core,
    private val fileService: FileService,
    private val languageService: LanguageService,
    private val taskService: TaskService
) : net.lazz.api.service.RestartServiceApi {

    private enum class FinalAction {
        KICK,
        LOBBY
    }

    private data class RestartWindow(
        val date: LocalDate,
        val time: LocalTime
    ) {
        val key: String = "${date}T${time}"
        val scheduledAt: LocalDateTime = LocalDateTime.of(date, time)
    }

    private val logger = ServiceLogger(plugin.logService, "RestartService")
    private val messages = CoreMessageResolver(plugin)
    private val userService by lazy { plugin.services.get<UserService>() }

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val warningOffsets = listOf(
        "warning_30m" to Duration.ofMinutes(30),
        "warning_20m" to Duration.ofMinutes(20),
        "warning_10m" to Duration.ofMinutes(10),
        "warning_5m" to Duration.ofMinutes(5),
        "warning_1m" to Duration.ofMinutes(1)
    )

    private val announcedKeys = ConcurrentHashMap.newKeySet<String>()
    private val restartDispatchQueued = AtomicBoolean(false)
    private val finalActionDispatched = AtomicBoolean(false)

    private lateinit var restartFile: FileObject<YamlConfiguration>

    private var autoEnabled = true
    @Volatile
    private var restartTimes: List<LocalTime> = emptyList()
    private var warningSoundKey: String = "NOTE_PLING"
    private var restartSoundKey: String = "WITHER_SHOOT"
    private var joinLockSeconds = 60
    private var postEmptyDelaySeconds = 30
    private var lobbyTransferTimeoutSeconds = 10
    private var finalAction = FinalAction.KICK
    private var lobbyServers: List<String> = emptyList()
    private var lobbyRotationIndex = 0

    @Volatile
    private var joinLocked = false

    @Volatile
    private var restartInProgress = false

    @Volatile
    private var waitingForEmpty = false

    @Volatile
    private var shutdownScheduled = false

    private var lastMonitorDate: LocalDate? = null
    private var countdownRemainingSeconds = 0
    private var activeRestartKey: String? = null

    companion object {
        private const val MONITOR_TASK = "restart-monitor"
        private const val COUNTDOWN_TASK = "restart-countdown"
        private const val WAIT_EMPTY_TASK = "restart-wait-empty"
        private const val LOBBY_FALLBACK_TASK = "restart-lobby-fallback"
        private const val SHUTDOWN_DELAY_TASK = "restart-shutdown-delay"
        private const val PROXY_CHANNEL = "BungeeCord"
        private const val FINAL_COUNTDOWN_SECONDS = 5
    }

    @OnLoad
    fun onLoad() {
        loadConfig()
    }

    @OnEnable
    fun onEnable() {
        plugin.getCommand("vrestart")?.setExecutor(RestartCommand(this))
        plugin.server.messenger.registerOutgoingPluginChannel(plugin, PROXY_CHANNEL)
        applyScheduler()
        logger.info("Restart service ready")
    }

    @OnDisable
    fun onDisable() {
        stopScheduler()
        plugin.server.messenger.unregisterOutgoingPluginChannel(plugin, PROXY_CHANNEL)
        resetState()
        logger.info("Restart service disabled")
    }

    fun reload(): Boolean {
        if (restartInProgress || waitingForEmpty || shutdownScheduled) {
            return false
        }

        stopScheduler()
        resetState()
        loadConfig()
        applyScheduler()
        return true
    }

    fun reloadLanguage(): Boolean {
        if (restartInProgress || waitingForEmpty || shutdownScheduled) {
            return false
        }

        languageService.reloadModule("core")
        return true
    }

    fun forceRestart(): Boolean {
        if (restartInProgress || waitingForEmpty || shutdownScheduled) {
            return false
        }

        beginRestartSequence(
            restartKey = "manual-${System.currentTimeMillis()}",
            remainingSeconds = FINAL_COUNTDOWN_SECONDS
        )
        return true
    }

    override fun isJoinBlocked(): Boolean {
        return joinLocked || restartInProgress || waitingForEmpty || shutdownScheduled
    }

    fun getJoinBlockedMessage(language: String): String {
        return languageService.getMessage("core", language, "restart.messages.join_locked")
    }

    override fun isRestarting(): Boolean = restartInProgress || waitingForEmpty || shutdownScheduled

    fun getRestartTimes(): List<LocalTime> {
        return restartTimes.toList()
    }

    fun getFinalActionMode(): String {
        return finalAction.name
    }

    fun isLobbyMode(): Boolean {
        return finalAction == FinalAction.LOBBY
    }

    override fun isAutoRestartEnabled(): Boolean {
        return autoEnabled
    }

    fun getJoinLockSeconds(): Int = joinLockSeconds

    fun getPostEmptyDelaySeconds(): Int = postEmptyDelaySeconds

    fun getLobbyServers(): List<String> = lobbyServers

    override fun getNextScheduledRestart(): LocalDateTime? {
        val now = LocalDateTime.now().withNano(0)
        val today = now.toLocalDate()

        return restartTimes
            .map { LocalDateTime.of(today, it) }
            .firstOrNull { !it.isBefore(now) }
            ?: restartTimes.firstOrNull()?.let { LocalDateTime.of(today.plusDays(1), it) }
    }

    fun toggleAutoRestart(): Boolean {
        autoEnabled = !autoEnabled
        saveConfig()
        applyScheduler()
        refreshRestartMenus()
        return autoEnabled
    }

    fun setAutoRestart(enabled: Boolean) {
        autoEnabled = enabled
        saveConfig()
        applyScheduler()
        refreshRestartMenus()
    }

    fun toggleFinalActionMode(): String {
        finalAction = if (finalAction == FinalAction.KICK) FinalAction.LOBBY else FinalAction.KICK

        if (finalAction == FinalAction.LOBBY && lobbyServers.isEmpty()) {
            finalAction = FinalAction.KICK
        }

        saveConfig()
        refreshRestartMenus()
        return finalAction.name
    }

    fun addRestartTime(time: LocalTime): Boolean {
        val normalized = time.withSecond(0).withNano(0)

        if (restartTimes.any { it == normalized }) {
            return false
        }

        restartTimes = (restartTimes + normalized).distinct().sorted()
        saveConfig()
        refreshRestartMenus()
        return true
    }

    fun removeRestartTime(time: LocalTime): Boolean {
        val normalized = time.withSecond(0).withNano(0)
        val newTimes = restartTimes.filterNot { it == normalized }

        if (newTimes.size == restartTimes.size) {
            return false
        }

        restartTimes = newTimes.sorted()
        saveConfig()
        refreshRestartMenus()
        return true
    }

    fun setRestartTimes(times: Collection<LocalTime>) {
        restartTimes = times
            .map { it.withSecond(0).withNano(0) }
            .distinct()
            .sorted()

        saveConfig()
        refreshRestartMenus()
    }

    private fun loadConfig() {
        restartFile = fileService.getYaml("restart.yml").ensureDefaults()

        val yaml = restartFile.yaml()
        yaml.options().copyDefaults(false)

        autoEnabled = yaml.getBoolean("restart.enabled", true)
        restartTimes = readConfiguredRestartTimes(yaml)

        joinLockSeconds = yaml.getInt("restart.timing.join_lock_seconds", 60).coerceAtLeast(1)
        postEmptyDelaySeconds = yaml.getInt("restart.timing.post_empty_delay_seconds", 30).coerceAtLeast(0)
        lobbyTransferTimeoutSeconds = yaml.getInt("restart.action.lobby_transfer_timeout_seconds", 10).coerceAtLeast(1)

        finalAction = when (yaml.getString("restart.action.mode", "KICK")?.uppercase()) {
            "LOBBY" -> FinalAction.LOBBY
            else -> FinalAction.KICK
        }

        lobbyServers = readConfiguredLobbyServers(yaml)

        warningSoundKey = normalizeSoundKey(
            yaml.getString("restart.sounds.warning"),
            "NOTE_PLING",
            "warning"
        )

        restartSoundKey = normalizeSoundKey(
            yaml.getString("restart.sounds.restart"),
            "WITHER_SHOOT",
            "restart"
        )

        if (finalAction == FinalAction.LOBBY && lobbyServers.isEmpty()) {
            logger.warn("Lobby mode is enabled but no lobby servers were configured. Falling back to KICK behavior.")
            finalAction = FinalAction.KICK
        }

        logger.info(
            "Restart config loaded: enabled=$autoEnabled, times=${restartTimes.joinToString(", ")}, " +
                "joinLock=${joinLockSeconds}s, postEmptyDelay=${postEmptyDelaySeconds}s, lobbyFallback=${lobbyTransferTimeoutSeconds}s, action=$finalAction, " +
                "lobbies=${if (lobbyServers.isEmpty()) "-" else lobbyServers.joinToString(", ")}, " +
                "warningSound=$warningSoundKey, restartSound=$restartSoundKey"
        )

        // Normaliza o arquivo para manter apenas nomes simples de som.
        saveConfig()
    }

    private fun saveConfig() {
        restartFile.set("restart.enabled", autoEnabled)
        restartFile.set("restart.times", restartTimes.map { it.format(timeFormatter) })
        restartFile.set("restart.timing.join_lock_seconds", joinLockSeconds)
        restartFile.set("restart.timing.post_empty_delay_seconds", postEmptyDelaySeconds)
        restartFile.set("restart.action.lobby_transfer_timeout_seconds", lobbyTransferTimeoutSeconds)
        restartFile.set("restart.action.mode", finalAction.name)
        restartFile.set("restart.action.lobby_servers", lobbyServers)
        restartFile.set("restart.sounds.warning", warningSoundKey)
        restartFile.set("restart.sounds.restart", restartSoundKey)
        restartFile.save()
    }

    private fun readConfiguredRestartTimes(yaml: YamlConfiguration): List<LocalTime> {
        val rawTimes = readRawList(yaml, "restart.times")

        return rawTimes
            .mapNotNull { raw ->
                val value = raw?.toString()?.trim().orEmpty()
                if (value.isEmpty()) {
                    return@mapNotNull null
                }

                runCatching { LocalTime.parse(value, timeFormatter) }
                    .getOrNull()
                    ?: run {
                        logger.warn("Invalid restart time ignored: $value")
                        null
                    }
            }
            .distinct()
            .sorted()
    }

    private fun readConfiguredLobbyServers(yaml: YamlConfiguration): List<String> {
        return buildList {
            addAll(
                readRawList(yaml, "restart.action.lobby_servers")
                    .mapNotNull { raw -> raw?.toString()?.trim()?.takeIf { it.isNotEmpty() } }
            )

            readRawValue(yaml, "restart.action.lobby_server")
                ?.toString()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let(::add)
        }
            .distinct()
    }

    private fun readRawList(yaml: YamlConfiguration, path: String): List<Any?> {
        return when (val value = readRawValue(yaml, path)) {
            is Collection<*> -> value.toList()
            is Array<*> -> value.toList()
            else -> emptyList()
        }
    }

    private fun readRawValue(yaml: YamlConfiguration, path: String): Any? {
        var current: Any? = yaml.getValues(false)

        for (segment in path.split('.')) {
            current = when (current) {
                is Map<*, *> -> current[segment]
                is org.bukkit.configuration.ConfigurationSection -> current.getValues(false)[segment]
                else -> return null
            }
        }

        return current
    }

    private fun applyScheduler() {
        taskService.cancel(MONITOR_TASK)

        if (!autoEnabled) {
            logger.info("Automatic restart scheduler is disabled in restart.yml")
            return
        }

        taskService.runTimerAsync(MONITOR_TASK, 1.seconds) {
            monitorTick()
        }
    }

    private fun stopScheduler() {
        taskService.cancel(MONITOR_TASK)
        taskService.cancel(COUNTDOWN_TASK)
        taskService.cancel(WAIT_EMPTY_TASK)
        taskService.cancel(LOBBY_FALLBACK_TASK)
        taskService.cancel(SHUTDOWN_DELAY_TASK)
    }

    private fun resetState() {
        joinLocked = false
        restartInProgress = false
        waitingForEmpty = false
        shutdownScheduled = false
        countdownRemainingSeconds = 0
        activeRestartKey = null
        lastMonitorDate = null
        announcedKeys.clear()
        restartDispatchQueued.set(false)
        finalActionDispatched.set(false)
    }

    private fun monitorTick() {
        if (restartInProgress || waitingForEmpty || shutdownScheduled || restartTimes.isEmpty()) {
            return
        }

        val now = LocalDateTime.now().withNano(0)
        val today = now.toLocalDate()

        if (lastMonitorDate != today) {
            announcedKeys.clear()
            lastMonitorDate = today
            joinLocked = false
        }

        for (time in restartTimes) {
            val window = RestartWindow(today, time)
            val secondsUntilRestart = Duration.between(now, window.scheduledAt).seconds.toInt()

            if (secondsUntilRestart < 0) {
                continue
            }

            lockJoinsIfNeeded(window, secondsUntilRestart)
            warnIfNeeded(window, now)

            if (secondsUntilRestart in 0..FINAL_COUNTDOWN_SECONDS) {
                if (restartDispatchQueued.compareAndSet(false, true)) {
                    taskService.runSync(COUNTDOWN_TASK) {
                        beginRestartSequence(window.key, secondsUntilRestart)
                    }
                }
                return
            }
        }
    }

    private fun lockJoinsIfNeeded(window: RestartWindow, secondsUntilRestart: Int) {
        if (joinLocked || secondsUntilRestart > joinLockSeconds) {
            return
        }

        joinLocked = true
        logger.info("Join locked for restart window ${window.key}")
    }

    private fun warnIfNeeded(window: RestartWindow, now: LocalDateTime) {
        warningOffsets.forEach { (messageKey, offset) ->
            val warnAt = window.scheduledAt.minus(offset)

            if (now != warnAt) {
                return@forEach
            }

            val key = announcementKey(window.key, messageKey)

            if (!announcedKeys.add(key)) {
                return@forEach
            }

            taskService.runSync("$MONITOR_TASK-warning-$key") {
                broadcast(messageKey, warningSound())
            }
        }
    }

    private fun beginRestartSequence(restartKey: String, remainingSeconds: Int) {
        if (restartInProgress || waitingForEmpty || shutdownScheduled) {
            return
        }

        restartInProgress = true
        joinLocked = true
        activeRestartKey = restartKey
        countdownRemainingSeconds = remainingSeconds.coerceAtLeast(0)

        taskService.cancel(COUNTDOWN_TASK)

        if (countdownRemainingSeconds <= 0) {
            broadcast("restart_now", restartSound())
            executeFinalAction()
            return
        }

        broadcastCountdown(countdownRemainingSeconds)
        countdownRemainingSeconds--

        scheduleCountdownTick()
    }

    private fun executeFinalAction() {
        logger.info("Restart countdown finished, executing final action: $finalAction")

        taskService.cancel(MONITOR_TASK)
        taskService.cancel(COUNTDOWN_TASK)

        if (finalActionDispatched.compareAndSet(false, true)) {
            when (finalAction) {
                FinalAction.KICK -> kickPlayers()
                FinalAction.LOBBY -> sendPlayersToLobby()
            }
        } else {
            logger.info("Final restart action already dispatched, skipping repeat attempt.")
        }

        if (Bukkit.getOnlinePlayers().isEmpty()) {
            beginShutdownDelay()
        } else {
            startWaitingForEmptyServer()
        }
    }

    private fun scheduleCountdownTick() {
        if (shutdownScheduled || finalActionDispatched.get()) {
            taskService.cancel(COUNTDOWN_TASK)
            return
        }

        taskService.runSyncLater(COUNTDOWN_TASK, 20L) {
            if (shutdownScheduled || finalActionDispatched.get()) {
                taskService.cancel(COUNTDOWN_TASK)
                return@runSyncLater
            }

            if (countdownRemainingSeconds > 0) {
                broadcastCountdown(countdownRemainingSeconds)
                countdownRemainingSeconds--
                scheduleCountdownTick()
                return@runSyncLater
            }

            taskService.cancel(COUNTDOWN_TASK)
            broadcast("restart_now", restartSound())
            executeFinalAction()
        }
    }

    private fun kickPlayers() {
        val players = Bukkit.getOnlinePlayers().toList()

        if (players.isEmpty()) {
            logger.info("No online players to kick before restart")
            return
        }

        players.forEach { player ->
            val message = resolveMessage(player, "restart.messages.kick_message")
            runCatching {
                player.kick(LegacyComponentSerializer.legacySection().deserialize(message))
            }.onFailure { ex ->
                logger.error("Error kicking ${player.name}: ${ex.message}")
            }
        }

        logger.info("Kicked ${players.size} player(s) for restart")
    }

    private fun broadcastCountdown(secondsRemaining: Int) {
        if (secondsRemaining in 1..FINAL_COUNTDOWN_SECONDS) {
            broadcastActionBar(secondsRemaining, warningSound())
            return
        }

        broadcast("warning_${secondsRemaining}s", warningSound())
    }

    private fun sendPlayersToLobby() {
        val players = Bukkit.getOnlinePlayers().toList()

        if (players.isEmpty()) {
            logger.info("No online players to transfer before restart")
            return
        }

        if (lobbyServers.isEmpty()) {
            logger.warn("Lobby mode active but no lobby servers configured. Falling back to kick.")
            kickPlayers()
            return
        }

        players.forEachIndexed { index, player ->
            val target = lobbyServers[(lobbyRotationIndex + index) % lobbyServers.size]

            runCatching {
                player.sendMessage(
                    resolveMessage(
                        player,
                        "restart.messages.sending_to_lobby",
                        "server" to target
                    )
                )
                sendBungeeConnect(player, target)
            }.onFailure { ex ->
                logger.error("Error sending ${player.name} to lobby $target: ${ex.message}")
            }
        }

        lobbyRotationIndex = (lobbyRotationIndex + players.size) % lobbyServers.size
        logger.info("Transferred ${players.size} player(s) to lobby servers: ${lobbyServers.joinToString(", ")}")

        scheduleLobbyTransferFallback(players.map { it.uniqueId }.toSet())
    }

    private fun sendBungeeConnect(player: Player, targetServer: String) {
        val output = ByteArrayOutputStream()
        DataOutputStream(output).use { data ->
            data.writeUTF("Connect")
            data.writeUTF(targetServer)
        }

        player.sendPluginMessage(plugin, PROXY_CHANNEL, output.toByteArray())
    }

    private fun scheduleLobbyTransferFallback(targetPlayers: Set<UUID>) {
        if (targetPlayers.isEmpty()) {
            return
        }

        taskService.cancel(LOBBY_FALLBACK_TASK)
        taskService.runSyncLater(LOBBY_FALLBACK_TASK, lobbyTransferTimeoutSeconds * 20L) {
            if (shutdownScheduled || finalActionDispatched.get()) {
                taskService.cancel(LOBBY_FALLBACK_TASK)
                return@runSyncLater
            }

            val stillOnline = targetPlayers
                .mapNotNull { Bukkit.getPlayer(it) }
                .filter { it.isOnline }

            if (stillOnline.isEmpty()) {
                taskService.cancel(LOBBY_FALLBACK_TASK)
                return@runSyncLater
            }

            logger.warn(
                "Lobby transfer timed out after ${lobbyTransferTimeoutSeconds}s for ${stillOnline.size} player(s). Falling back to kick."
            )

            stillOnline.forEach { player ->
                val message = resolveMessage(player, "restart.messages.lobby_transfer_timeout_kick_message")
                runCatching {
                    player.kick(LegacyComponentSerializer.legacySection().deserialize(message))
                }.onFailure { ex ->
                    logger.error("Error kicking ${player.name} after lobby timeout: ${ex.message}")
                }
            }

            taskService.cancel(LOBBY_FALLBACK_TASK)

            if (Bukkit.getOnlinePlayers().isEmpty()) {
                beginShutdownDelay()
            }
        }
    }

    private fun broadcastActionBar(secondsRemaining: Int, sound: Sound) {
        val players = Bukkit.getOnlinePlayers()

        if (players.isEmpty()) {
            logger.info("Actionbar skipped for countdown $secondsRemaining (no players online)")
            return
        }

        players.forEach { player ->
            val language = userService.getLoaded(player.uniqueId)?.getLanguage()
                ?: languageService.defaultLanguage
            val timeLabel = languageService.formatQuantity(
                "core",
                language,
                "restart.units.second",
                secondsRemaining
            )
            val message = messages.get(
                player,
                "restart.messages.warning_5s",
                "time" to timeLabel
            )

            if (!message.isNullOrBlank()) {
                runCatching {
                    player.sendActionBar(LegacyComponentSerializer.legacySection().deserialize(message))
                }
            }

            runCatching {
                player.playSound(player.location, sound, 1.0f, 1.0f)
            }
        }
    }

    private fun startWaitingForEmptyServer() {
        if (waitingForEmpty || shutdownScheduled) {
            return
        }

        val online = Bukkit.getOnlinePlayers().size

        if (online == 0) {
            beginShutdownDelay()
            return
        }

        waitingForEmpty = true
        logger.info("Waiting for $online player(s) to leave before restart")

        taskService.cancel(WAIT_EMPTY_TASK)
        taskService.runTimerSync(WAIT_EMPTY_TASK, 20L, 20L) {
            if (Bukkit.getOnlinePlayers().isEmpty()) {
                taskService.cancel(WAIT_EMPTY_TASK)
                waitingForEmpty = false
                beginShutdownDelay()
            }
        }
    }

    private fun beginShutdownDelay() {
        if (shutdownScheduled) {
            return
        }

        shutdownScheduled = true
        taskService.cancel(SHUTDOWN_DELAY_TASK)
        taskService.cancel(LOBBY_FALLBACK_TASK)

        logger.info("Server is empty. Restart will happen in ${postEmptyDelaySeconds}s")

        if (postEmptyDelaySeconds <= 0) {
            shutdownNow()
            return
        }

        taskService.runSyncLater(SHUTDOWN_DELAY_TASK, postEmptyDelaySeconds * 20L) {
            shutdownNow()
        }
    }

    private fun shutdownNow() {
        logger.info("Executing Bukkit shutdown")
        Bukkit.shutdown()
    }

    private fun refreshRestartMenus() {
        SmartInventorySyncRegistry.refresh(plugin, "restart")
    }

    private fun broadcast(messageKey: String, sound: Sound) {
        val players = Bukkit.getOnlinePlayers()

        if (players.isEmpty()) {
            logger.info("Broadcast skipped for $messageKey (no players online)")
            return
        }

        players.forEach { player ->
            messages.getList(player, "restart.messages.$messageKey")
                .forEach(player::sendMessage)

            runCatching {
                player.playSound(player.location, sound, 1.0f, 1.0f)
            }
        }
    }

    private fun resolveMessage(
        player: Player,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String {
        return messages.get(player, key, *placeholders)
    }

    private fun warningSound(): Sound {
        return resolveSound(warningSoundKey, Sound.BLOCK_NOTE_BLOCK_PLING, "warning")
    }

    private fun restartSound(): Sound {
        return resolveSound(restartSoundKey, Sound.ENTITY_WITHER_SHOOT, "restart")
    }

    private fun normalizeSoundKey(raw: String?, fallback: String, label: String): String {
        val soundName = raw?.trim()

        if (soundName.isNullOrEmpty()) {
            return fallback
        }

        val resolved = resolveSoundByName(soundName)
        if (resolved != null) {
            return normalizeToModernKey(soundName)
        }

        logger.warn("Invalid restart sound for $label: $soundName. Using $fallback")
        return fallback
    }

    private fun normalizeToModernKey(input: String): String {
        return when (val clean = input.trim().removePrefix("minecraft:").lowercase()) {
            "note_pling", "block_note_block_pling", "block.note_block.pling" ->
                "minecraft:block.note_block.pling"

            "wither_shoot", "entity_wither_shoot", "entity.wither.shoot" ->
                "minecraft:entity.wither.shoot"

            else -> {
                if (clean.contains('_')) {
                    "minecraft:${clean.replace('_', '.')}"
                } else {
                    "minecraft:$clean"
                }
            }
        }
    }

    private fun resolveSound(raw: String, fallback: Sound, label: String): Sound {
        val resolved = resolveSoundByName(raw)
        if (resolved != null) return resolved

        logger.warn("Invalid restart sound for $label: ${raw.trim()}. Using $fallback")
        return fallback
    }

    private fun resolveSoundByName(raw: String): Sound? {
        val soundName = raw.trim()
        if (soundName.isEmpty()) return null

        val candidates = when (soundName.lowercase()) {
            "note_pling", "block_note_block_pling" -> listOf(
                "minecraft:block.note_block.pling",
                "block.note_block.pling",
                "minecraft:block_note_block_pling",
                "block_note_block_pling"
            )

            "wither_shoot", "entity_wither_shoot" -> listOf(
                "minecraft:entity.wither.shoot",
                "entity.wither.shoot",
                "minecraft:entity_wither_shoot",
                "entity_wither_shoot"
            )

            else -> {
                val normalized = soundName.removePrefix("minecraft:").trim()

                buildList {
                    add("minecraft:$normalized")
                    add(normalized)

                    if (normalized.contains('_')) {
                        val dotted = normalized.lowercase().replace('_', '.')
                        add("minecraft:$dotted")
                        add(dotted)
                    }

                    if (normalized.contains('.')) {
                        val underscored = normalized.lowercase().replace('.', '_')
                        add("minecraft:$underscored")
                        add(underscored)
                    }
                }
            }
        }

        for (candidate in candidates.distinct()) {
            val key = parseSoundKey(candidate) ?: continue
            Registry.SOUNDS.get(key)?.let { return it }
        }

        return null
    }

    private fun parseSoundKey(raw: String): NamespacedKey? {
        val value = raw.trim()
        if (value.isEmpty()) return null

        return if (value.contains(':')) {
            NamespacedKey.fromString(value)
        } else {
            NamespacedKey.minecraft(value.lowercase())
        }
    }

    private fun announcementKey(windowKey: String, messageKey: String): String {
        return "$windowKey:$messageKey"
    }

    fun activeKey(): String? = activeRestartKey
}
