package net.lazz.modules.voxynpc.service

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.manager.server.ServerVersion
import com.github.retrooper.packetevents.protocol.npc.NPC
import com.github.retrooper.packetevents.protocol.player.GameMode
import com.github.retrooper.packetevents.protocol.player.TextureProperty
import com.github.retrooper.packetevents.protocol.player.UserProfile
import com.github.retrooper.packetevents.util.MojangAPIUtil
import io.github.retrooper.packetevents.util.SpigotConversionUtil
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.lazz.core.Core
import net.lazz.core.services.log.ServiceLogger
import net.lazz.core.services.module.api.ModuleAPI as GlobalModuleAPI
import net.lazz.core.services.module.api.ModuleCallable
import net.lazz.core.services.module.api.ReflectAPI
import net.lazz.core.services.module.api.annotation.ModuleAPI
import net.lazz.core.services.module.service.ModuleService
import net.lazz.core.services.smartiventory.SmartInventorySyncRegistry
import net.lazz.core.services.task.TaskService
import net.lazz.core.services.user.UserService
import net.lazz.modules.voxynpc.model.LocalizedHologramState
import net.lazz.modules.voxynpc.model.VoxynpcRecord
import net.lazz.modules.voxynpc.model.VoxynpcSnapshot
import net.lazz.modules.voxynpc.packet.IPacket
import net.lazz.modules.voxynpc.packet.PacketImpl
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams.CollisionRule
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams.NameTagVisibility
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams.OptionData
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams.ScoreBoardTeamInfo
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams.TeamMode
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.ItemStack
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds
import kotlin.math.sqrt

@ModuleAPI("voxynpc")
class VoxynpcService(
    private val core: Core,
    private val taskService: TaskService,
    private val userService: UserService
) : ModuleService, ModuleCallable, Listener {

    private val packetLayer = PacketImpl.PacketEvents.impl

    private val logger = ServiceLogger(core.logService, "VoxynpcService")
    private val logPrefix = "Voxynpc"
    private val npcsById = ConcurrentHashMap<String, VoxynpcRecord>()
    private val npcsByEntityId = ConcurrentHashMap<Int, String>()
    private val skinCache = ConcurrentHashMap<String, ResolvedSkin>()
    private val started = AtomicBoolean(false)
    private val debugEnabled = AtomicBoolean(false)
    private val visibilityPlanningRunning = AtomicBoolean(false)

    private val requireLoadedUser = true
    private val refreshIntervalTicks = 20L
    private val visibilityTaskName = "voxynpc-visibility"
    private val visibilityPlanTaskName = "voxynpc-visibility-plan"
    private val visibilityApplyTaskName = "voxynpc-visibility-apply"
    private val visibilityPlanBatchSize = 32
    private val visibilityApplyBatchSize = 64
    private val visibilitySeedInterval = (refreshIntervalTicks * 50L).milliseconds
    private val visibilityPlanInterval = 100.milliseconds
    private val visibilityRefreshQueue = ConcurrentLinkedQueue<String>()
    private val visibilityRefreshQueued = ConcurrentHashMap.newKeySet<String>()
    private val visibilityDecisionQueue = ConcurrentLinkedQueue<String>()
    private val visibilityDecisionQueued = ConcurrentHashMap.newKeySet<String>()
    private val visibilityDecisionByKey = ConcurrentHashMap<String, VisibilityDecision>()
    private val visibilityDesiredState = ConcurrentHashMap<String, Boolean>()

    companion object {
        const val DEFAULT_SPAWN_DISTANCE = 20.0
        const val DEFAULT_DESPAWN_DISTANCE = 20.0
        const val DEFAULT_HOLOGRAM_OFFSET = 2.2
    }

    private data class ResolvedSkin(
        val uuid: UUID,
        val textureProperties: List<TextureProperty>
    )

    private data class VisibilityPlayerSnapshot(
        val uuid: UUID,
        val name: String,
        val worldName: String?,
        val x: Double,
        val y: Double,
        val z: Double,
        val loaded: Boolean,
        val language: String?
    )

    private data class VisibilityNpcSnapshot(
        val id: String,
        val worldName: String?,
        val x: Double,
        val y: Double,
        val z: Double,
        val spawnDistance: Double,
        val despawnDistance: Double
    )

    private data class VisibilityDecision(
        val npcId: String,
        val playerUuid: UUID,
        val playerName: String,
        val visible: Boolean,
        val distance: Double,
        val reason: String,
        val language: String?
    )

    private data class VisibilityPlanContext(
        val players: List<VisibilityPlayerSnapshot>,
        val npcs: List<VisibilityNpcSnapshot>
    )

    private fun normalizeId(id: String): String {
        return id.trim().lowercase(Locale.ROOT)
    }

    private fun normalizeLanguageCode(language: String): String {
        return language.trim().lowercase(Locale.ROOT)
    }

    private fun hasLocalizedHologram(record: VoxynpcRecord): Boolean {
        return record.hologramLinesByLanguage.values.any { it.isNotEmpty() }
    }

    private fun hasAnyHologramLines(record: VoxynpcRecord): Boolean {
        return record.hologramLines.isNotEmpty() || hasLocalizedHologram(record)
    }

    private fun isVoxyHologramsReady(): Boolean {
        if (!GlobalModuleAPI.has("voxyholograms")) {
            return false
        }

        return runCatching {
            GlobalModuleAPI.callAs<Boolean>("voxyholograms", "isStarted") == true
            }.getOrDefault(false)
    }

    fun isHologramBackendReady(): Boolean {
        return isVoxyHologramsReady()
    }

    fun getAnimationNames(): List<String> {
        if (!isVoxyHologramsReady()) {
            return emptyList()
        }

        return runCatching {
            when (val raw = GlobalModuleAPI.call("voxyholograms", "getAnimationNames")) {
                is Iterable<*> -> raw.mapNotNull { it?.toString() }
                is Array<*> -> raw.mapNotNull { it?.toString() }
                else -> emptyList()
            }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        }.getOrDefault(emptyList())
    }

    private fun defaultHologramLanguage(record: VoxynpcRecord): String? {
        return record.hologramLinesByLanguage.keys.firstOrNull()
    }

    private fun resolveLocalizedHologramLines(record: VoxynpcRecord, language: String): List<Any?>? {
        val normalized = normalizeLanguageCode(language)
        val primary = record.hologramLinesByLanguage[normalized]
            ?.mapNotNull { it }
            .orEmpty()

        if (primary.isNotEmpty()) {
            return primary
        }

        val defaultLanguage = defaultHologramLanguage(record)
        if (defaultLanguage != null && defaultLanguage != normalized) {
            val fallback = record.hologramLinesByLanguage[defaultLanguage]
                ?.mapNotNull { it }
                .orEmpty()

            if (fallback.isNotEmpty()) {
                return fallback
            }
        }

        val firstAvailable = record.hologramLinesByLanguage.entries.firstOrNull { it.value.isNotEmpty() }
        return firstAvailable?.value?.mapNotNull { it }
    }

    private fun resolveLocalizedHologramLanguage(player: Player): String? {
        val user = userService.getLoaded(player.uniqueId) ?: return null
        return normalizeLanguageCode(user.getLanguage())
    }

    private fun <T> callSyncResult(block: () -> T): T {
        if (Bukkit.isPrimaryThread()) {
            return block()
        }

        val future = CompletableFuture<T>()
        core.server.scheduler.runTask(core, Runnable {
            try {
                future.complete(block())
            } catch (ex: Throwable) {
                future.completeExceptionally(ex)
            }
        })
        return future.join()
    }

    private fun ensureStarted() {
        check(started.get()) {
            "Voxynpc is not started. Make sure PacketEvents is installed and the module is enabled."
        }
    }

    private fun notifyMenus() {
        SmartInventorySyncRegistry.refresh(core, "modules")
        SmartInventorySyncRegistry.refresh(core, "module:voxynpc")
    }

    private fun debug(message: String) {
        if (debugEnabled.get()) {
            core.logger.warning("[DEBUG] [$logPrefix] $message")
        }
    }

    private fun formatDistance(value: Double): String {
        return String.format(Locale.ROOT, "%.2f", value)
    }

    private fun describeLocation(location: Location?): String {
        if (location == null) {
            return "null"
        }

        val worldName = location.world?.name ?: "null"
        return "$worldName@(${formatDistance(location.x)}, ${formatDistance(location.y)}, ${formatDistance(location.z)})"
    }

    private fun currentNpcDisplayName(record: VoxynpcRecord, hidden: Boolean): Component {
        return if (hidden) {
            Component.empty()
        } else {
            Component.text(record.name)
        }
    }

    private fun isHologramPresentationHidden(record: VoxynpcRecord): Boolean {
        return record.hologramId != null || (hasLocalizedHologram(record) && isVoxyHologramsReady())
    }

    private fun spawnedViewerChannels(record: VoxynpcRecord): List<Pair<Player, Any>> {
        return Bukkit.getOnlinePlayers().mapNotNull { player ->
            val channel = packetLayer.playerChannel(player) ?: return@mapNotNull null
            if (!record.npc.hasSpawned(channel)) {
                return@mapNotNull null
            }

            player to channel
        }
    }

    private fun sendNpcDisplayNameUpdate(record: VoxynpcRecord, channel: Any, displayName: Component) {
        val protocolManager = PacketEvents.getAPI().getProtocolManager()
        val version = PacketEvents.getAPI().getServerManager().getVersion()

        runCatching {
            if (version.isNewerThanOrEquals(ServerVersion.V_1_19_3)) {
                protocolManager.sendPacket(
                    channel,
                    WrapperPlayServerPlayerInfoUpdate(
                        WrapperPlayServerPlayerInfoUpdate.Action.UPDATE_DISPLAY_NAME,
                        WrapperPlayServerPlayerInfoUpdate.PlayerInfo(
                            record.npc.getProfile(),
                            true,
                            record.npc.getDisplayPing(),
                            record.npc.getGameMode(),
                            displayName,
                            null
                        )
                    )
                )
            } else {
                protocolManager.sendPacket(
                    channel,
                    WrapperPlayServerPlayerInfo(
                        WrapperPlayServerPlayerInfo.Action.UPDATE_DISPLAY_NAME,
                        WrapperPlayServerPlayerInfo.PlayerData(
                            displayName,
                            record.npc.getProfile(),
                            record.npc.getGameMode(),
                            record.npc.getDisplayPing()
                        )
                    )
                )
            }
        }.onFailure { ex ->
            debug("Failed to sync tab name for NPC '${record.id}': ${ex.message}")
        }
    }

    private fun sendNpcHiddenNameTagUpdate(record: VoxynpcRecord, channel: Any) {
        val protocolManager = PacketEvents.getAPI().getProtocolManager()
        val teamName = record.npc.getTeamName()
        val entityName = record.npc.getProfile().getName()
        val hiddenTeam = ScoreBoardTeamInfo(
            Component.text(teamName),
            Component.empty(),
            Component.empty(),
            NameTagVisibility.NEVER,
            CollisionRule.ALWAYS,
            NamedTextColor.WHITE,
            OptionData.NONE
        )

        runCatching {
            protocolManager.sendPacket(
                channel,
                WrapperPlayServerTeams(teamName, TeamMode.REMOVE, null as ScoreBoardTeamInfo?, emptyList<String>())
            )
            protocolManager.sendPacket(
                channel,
                WrapperPlayServerTeams(teamName, TeamMode.CREATE, hiddenTeam, listOf(entityName))
            )
        }.onFailure { ex ->
            debug("Failed to hide NPC name tag for '${record.id}': ${ex.message}")
        }
    }

    private fun applySpawnedNpcPresentation(record: VoxynpcRecord, player: Player, channel: Any) {
        val hidden = isHologramPresentationHidden(record)

        if (hidden) {
            sendNpcHiddenNameTagUpdate(record, channel)
        }

        if (hasLocalizedHologram(record)) {
            syncLocalizedHologram(record, player)
        }
    }

    private fun syncLocalizedHologram(
        record: VoxynpcRecord,
        player: Player,
        updateLocation: Boolean = false
    ): Boolean {
        if (!hasLocalizedHologram(record)) {
            return false
        }

        if (!isVoxyHologramsReady()) {
            debug("NPC '${record.id}' localized hologram skipped: voxyholograms module is not available.")
            return false
        }

        val language = resolveLocalizedHologramLanguage(player) ?: run {
            debug("NPC '${record.id}' localized hologram skipped for ${player.name}: user not loaded.")
            clearLocalizedHologramForPlayer(record, player)
            return false
        }
        val lines = resolveLocalizedHologramLines(record, language) ?: return false
        val state = record.localizedHolograms[player.uniqueId]
        val hologramLocation = hologramLocation(record)

        if (state != null && state.language == language) {
            val exists = runCatching {
                GlobalModuleAPI.callAs<Boolean>("voxyholograms", "exists", state.hologramId) == true
            }.getOrDefault(false)

            if (!exists) {
                record.localizedHolograms.remove(player.uniqueId)
            } else {
                if (updateLocation) {
                    runCatching {
                        GlobalModuleAPI.call("voxyholograms", "teleport", state.hologramId, hologramLocation)
                    }
                    runCatching {
                        GlobalModuleAPI.call(
                            "voxyholograms",
                            "setVisibilityDistances",
                            state.hologramId,
                            record.spawnDistance,
                            record.despawnDistance
                        )
                    }
                    runCatching {
                        GlobalModuleAPI.call("voxyholograms", "refreshVisibility", state.hologramId)
                    }
                }

                return true
            }
        }

        if (state != null) {
            debug(
                "Replacing localized hologram '${state.hologramId}' for NPC '${record.id}' and ${player.name}: " +
                        "${state.language} -> $language"
            )
            runCatching {
                GlobalModuleAPI.call("voxyholograms", "remove", state.hologramId)
            }
        }

        val hologramId = runCatching {
            GlobalModuleAPI.callAs<String>(
                "voxyholograms",
                "createPrivateLines",
                player.uniqueId,
                record.location.clone(), // VoxyHolograms applies offsetY internally.
                lines,
                record.spawnDistance,
                record.despawnDistance,
                record.hologramOffset
            )
        }.getOrNull()

        if (hologramId == null) {
            debug("Failed to create localized hologram for NPC '${record.id}' and ${player.name} in language '$language'.")
            return false
        }

        record.localizedHolograms[player.uniqueId] = LocalizedHologramState(hologramId, language)
        debug(
            "Localized hologram '$hologramId' created for NPC '${record.id}' and ${player.name} in language '$language'."
        )
        return true
    }

    private fun clearLocalizedHologramForPlayer(record: VoxynpcRecord, player: Player): Boolean {
        val state = record.localizedHolograms.remove(player.uniqueId) ?: return false

        if (isVoxyHologramsReady()) {
            runCatching {
                GlobalModuleAPI.call("voxyholograms", "remove", state.hologramId)
            }
        }

        debug("Localized hologram '${state.hologramId}' removed from NPC '${record.id}' for ${player.name}.")
        return true
    }

    private fun removeHologramEntities(record: VoxynpcRecord) {
        val hologramId = record.hologramId

        if (hologramId != null && GlobalModuleAPI.has("voxyholograms")) {
            debug("Removing hologram '$hologramId' from NPC '${record.id}'.")
            runCatching {
                GlobalModuleAPI.call("voxyholograms", "remove", hologramId)
            }
        } else if (hologramId != null) {
            debug("NPC '${record.id}' hologram '$hologramId' could not be removed because voxyholograms is unavailable.")
        } else {
            debug("NPC '${record.id}' has no hologram to clear.")
        }

        if (record.localizedHolograms.isNotEmpty()) {
            debug("Removing ${record.localizedHolograms.size} localized hologram(s) from NPC '${record.id}'.")
            if (isVoxyHologramsReady()) {
                record.localizedHolograms.values.forEach { state ->
                    runCatching {
                        GlobalModuleAPI.call("voxyholograms", "remove", state.hologramId)
                    }
                }
            }
        }
    }

    private fun clearLocalizedHologramsForPlayer(player: Player) {
        if (isVoxyHologramsReady()) {
            runCatching {
                GlobalModuleAPI.call("voxyholograms", "clearPlayerHolograms", player.uniqueId)
            }
        }

        npcsById.values.forEach { record ->
            record.localizedHolograms.remove(player.uniqueId)
        }
    }

    private fun refreshLocalizedHolograms(record: VoxynpcRecord): Int {
        if (!hasLocalizedHologram(record) || record.localizedHolograms.isEmpty()) {
            return 0
        }

        var updated = 0
        spawnedViewerChannels(record).forEach { (player, _) ->
            if (syncLocalizedHologram(record, player, updateLocation = true)) {
                updated++
            }
        }
        return updated
    }

    private fun syncNpcPresentation(record: VoxynpcRecord) {
        val hidden = isHologramPresentationHidden(record)
        val displayName = currentNpcDisplayName(record, hidden)
        val viewers = spawnedViewerChannels(record)

        record.npc.setTabName(displayName)
        record.npc.setNameColor(NamedTextColor.WHITE)

        if (hidden) {
            viewers.forEach { (_, channel) ->
                sendNpcHiddenNameTagUpdate(record, channel)
                sendNpcDisplayNameUpdate(record, channel, displayName)
            }
            return
        }

        record.npc.updateNameTag()
        viewers.forEach { (_, channel) ->
            sendNpcDisplayNameUpdate(record, channel, displayName)
        }
    }

    private fun visibilityKey(npcId: String, playerUuid: UUID): String {
        return "$npcId|$playerUuid"
    }

    private fun requestVisibilityRefresh(id: String, reason: String, log: Boolean = true) {
        val key = normalizeId(id)

        if (visibilityRefreshQueued.add(key)) {
            visibilityRefreshQueue.offer(key)
            if (log) {
                debug(
                    "Queued NPC '$key' for visibility refresh ($reason). " +
                            "Pending refresh requests=${visibilityRefreshQueue.size}"
                )
            }
        } else if (log) {
            debug("NPC '$key' already queued for visibility refresh ($reason).")
        }
    }

    private fun requestFullVisibilityRefresh(reason: String, log: Boolean = true) {
        if (npcsById.isEmpty()) {
            if (log) {
                debug("Skipping full visibility refresh ($reason): no NPCs registered.")
            }
            return
        }

        npcsById.keys.forEach { id ->
            requestVisibilityRefresh(id, reason, log = false)
        }

        if (log) {
            debug(
                "Queued full visibility refresh ($reason) for ${npcsById.size} NPC(s). " +
                        "Pending refresh requests=${visibilityRefreshQueue.size}"
            )
        }
    }

    private fun drainVisibilityRefreshBatch(limit: Int): List<String> {
        val batch = mutableListOf<String>()

        repeat(limit) {
            val id = visibilityRefreshQueue.poll() ?: return@repeat
            visibilityRefreshQueued.remove(id)
            batch.add(id)
        }

        return batch
    }

    private fun queueVisibilityDecision(decision: VisibilityDecision, force: Boolean = false) {
        val key = visibilityKey(decision.npcId, decision.playerUuid)
        val previous = visibilityDesiredState.put(key, decision.visible)

        if (!force && previous == decision.visible) {
            return
        }

        visibilityDecisionByKey[key] = decision

        if (visibilityDecisionQueued.add(key)) {
            visibilityDecisionQueue.offer(key)
        }
    }

    private fun shouldForceLocalizedPresentationRefresh(
        record: VoxynpcRecord,
        decision: VisibilityDecision,
        hologramBackendReady: Boolean
    ): Boolean {
        if (!decision.visible) {
            return false
        }

        if (!hasLocalizedHologram(record)) {
            return false
        }

        if (!hologramBackendReady) {
            return true
        }

        val language = decision.language ?: return true
        val state = record.localizedHolograms[decision.playerUuid] ?: return true

        return state.language != language
    }

    private fun requeueVisibilityDecision(decision: VisibilityDecision) {
        val key = visibilityKey(decision.npcId, decision.playerUuid)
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

    private fun clearPendingVisibilityForNpc(id: String) {
        val key = normalizeId(id)
        val prefix = "$key|"

        visibilityRefreshQueue.removeIf { it == key }
        visibilityRefreshQueued.remove(key)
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

    private fun captureVisibilityPlanContext(batchIds: List<String>): VisibilityPlanContext {
        val players = Bukkit.getOnlinePlayers().map { player ->
            val location = player.location
            val loadedUser = if (requireLoadedUser) {
                userService.getLoaded(player.uniqueId)
            } else {
                userService.get(player.uniqueId)
            }
            val loaded = loadedUser?.loaded == true
            VisibilityPlayerSnapshot(
                uuid = player.uniqueId,
                name = player.name,
                worldName = location.world?.name,
                x = location.x,
                y = location.y,
                z = location.z,
                loaded = loaded,
                language = loadedUser?.getLanguage()?.let { normalizeLanguageCode(it) }
            )
        }

        val npcs = batchIds.mapNotNull { id ->
            val record = npcsById[id] ?: return@mapNotNull null
            val location = record.location
            VisibilityNpcSnapshot(
                id = record.id,
                worldName = location.world?.name,
                x = location.x,
                y = location.y,
                z = location.z,
                spawnDistance = record.spawnDistance,
                despawnDistance = record.despawnDistance
            )
        }

        return VisibilityPlanContext(players = players, npcs = npcs)
    }

    private fun evaluateVisibilityDecision(
        npc: VisibilityNpcSnapshot,
        player: VisibilityPlayerSnapshot
    ): VisibilityDecision? {
        if (!player.loaded) {
            return VisibilityDecision(
                npcId = npc.id,
                playerUuid = player.uuid,
                playerName = player.name,
                visible = false,
                distance = 0.0,
                reason = "user not loaded",
                language = player.language
            )
        }

        if (player.worldName == null || npc.worldName == null || player.worldName != npc.worldName) {
            return VisibilityDecision(
                npcId = npc.id,
                playerUuid = player.uuid,
                playerName = player.name,
                visible = false,
                distance = 0.0,
                reason = "different world",
                language = player.language
            )
        }

        val dx = player.x - npc.x
        val dy = player.y - npc.y
        val dz = player.z - npc.z
        val distanceSquared = dx * dx + dy * dy + dz * dz
        val distance = sqrt(distanceSquared)
        val spawnDistanceSquared = npc.spawnDistance * npc.spawnDistance
        val despawnDistanceSquared = npc.despawnDistance * npc.despawnDistance

        return when {
            distanceSquared <= spawnDistanceSquared -> {
                VisibilityDecision(
                    npcId = npc.id,
                    playerUuid = player.uuid,
                    playerName = player.name,
                    visible = true,
                    distance = distance,
                    reason = "inside spawn area",
                    language = player.language
                )
            }

            distanceSquared > despawnDistanceSquared -> {
                VisibilityDecision(
                    npcId = npc.id,
                    playerUuid = player.uuid,
                    playerName = player.name,
                    visible = false,
                    distance = distance,
                    reason = "outside despawn area",
                    language = player.language
                )
            }

            else -> null
        }
    }

    private fun planVisibilityBatch(batchIds: List<String>) {
        if (batchIds.isEmpty()) {
            return
        }

        val context = callSyncResult { captureVisibilityPlanContext(batchIds) }
        if (context.players.isEmpty()) {
            debug(
                "Visibility plan skipped for ${batchIds.size} NPC(s): no players online. " +
                        "Pending refresh requests=${visibilityRefreshQueue.size}"
            )
            return
        }

        if (context.npcs.isEmpty()) {
            return
        }

        var planned = 0

        context.npcs.forEach { npc ->
            val record = npcsById[npc.id] ?: return@forEach
            val hologramBackendReady = isVoxyHologramsReady()
            context.players.forEach { player ->
                evaluateVisibilityDecision(npc, player)?.let { decision ->
                    queueVisibilityDecision(
                        decision,
                        force = shouldForceLocalizedPresentationRefresh(
                            record = record,
                            decision = decision,
                            hologramBackendReady = hologramBackendReady
                        )
                    )
                    planned++
                }
            }
        }

        if (planned > 0) {
            debug(
                "Planned $planned visibility decision(s) for ${context.npcs.size} NPC(s) " +
                        "and ${context.players.size} player(s). Pending decisions=${visibilityDecisionQueue.size}"
            )
        }
    }

    private fun drainVisibilityDecisions() {
        val batch = drainVisibilityDecisionBatch(visibilityApplyBatchSize)
        if (batch.isEmpty()) {
            return
        }

        debug(
            "Applying ${batch.size} visibility decision(s). " +
                    "Pending decisions=${visibilityDecisionQueue.size}, pending refreshes=${visibilityRefreshQueue.size}"
        )

        batch.forEach { decision ->
            val record = npcsById[decision.npcId] ?: run {
                debug("Skipping visibility decision for deleted NPC '${decision.npcId}'.")
                return@forEach
            }

            val player = Bukkit.getPlayer(decision.playerUuid) ?: run {
                debug(
                    "Skipping visibility decision for NPC '${decision.npcId}': " +
                            "player ${decision.playerName} (${decision.playerUuid}) is offline."
                )
                clearPendingVisibilityForPlayer(decision.playerUuid)
                return@forEach
            }

            val channel = packetLayer.playerChannel(player) ?: run {
                debug(
                    "Skipping visibility decision for NPC '${decision.npcId}' and ${player.name}: " +
                            "packet channel unavailable."
                )
                requeueVisibilityDecision(decision)
                return@forEach
            }

            val shown = record.npc.hasSpawned(channel)

            if (decision.visible) {
                if (!shown) {
                    debug(
                        "Applying spawn decision for NPC '${decision.npcId}' -> ${player.name}. " +
                                "distance=${formatDistance(decision.distance)} reason=${decision.reason}"
                    )
                    record.npc.spawn(channel)
                    applySpawnedNpcPresentation(record, player, channel)
                } else {
                    applySpawnedNpcPresentation(record, player, channel)
                }
            } else {
                if (shown) {
                    debug(
                        "Applying unspawn decision for NPC '${decision.npcId}' -> ${player.name}. " +
                                "distance=${formatDistance(decision.distance)} reason=${decision.reason}"
                    )
                    record.npc.despawn(channel)
                }
                clearLocalizedHologramForPlayer(record, player)
            }
        }
    }

    fun packetImpl(): IPacket {
        return packetLayer
    }

    private fun hologramLocation(record: VoxynpcRecord): Location {
        return record.location.clone().add(0.0, record.hologramOffset, 0.0)
    }

    private fun ensureAttachedHologram(record: VoxynpcRecord): Boolean {
        if (record.hologramLines.isEmpty()) {
            debug("NPC '${record.id}' has no hologram lines to attach.")
            return false
        }

        if (!GlobalModuleAPI.has("voxyholograms")) {
            debug("NPC '${record.id}' hologram skipped: voxyholograms module is not available.")
            record.hologramId = null
            return false
        }

        if (record.hologramId != null) {
            debug("NPC '${record.id}' hologram already attached with id '${record.hologramId}'.")
            return true
        }

        debug(
            "Creating hologram for NPC '${record.id}' at ${describeLocation(hologramLocation(record))} " +
                    "with ${record.hologramLines.size} line(s), spawn=${formatDistance(record.spawnDistance)}, " +
                    "despawn=${formatDistance(record.despawnDistance)}, offset=${formatDistance(record.hologramOffset)}"
        )

        val hologramId = runCatching {
            GlobalModuleAPI.callAs<String>(
                "voxyholograms",
                "createGlobalLines",
                record.location.clone(),
                record.hologramLines,
                record.spawnDistance,
                record.despawnDistance,
                record.hologramOffset
            )
        }.getOrNull()

        record.hologramId = hologramId

        if (hologramId != null) {
            debug("NPC '${record.id}' hologram created with id '$hologramId'.")
            runCatching {
                GlobalModuleAPI.call("voxyholograms", "refreshVisibility", hologramId)
            }
            syncNpcPresentation(record)
        } else {
            debug("NPC '${record.id}' hologram creation failed.")
        }

        return hologramId != null
    }

    private fun refreshAttachedHologram(record: VoxynpcRecord): Boolean {
        if (hasLocalizedHologram(record)) {
            val updated = refreshLocalizedHolograms(record)
            debug("NPC '${record.id}' localized hologram refresh applied to $updated viewer(s).")
            return true
        }

        if (!ensureAttachedHologram(record)) {
            debug("NPC '${record.id}' hologram refresh skipped: hologram is not attached.")
            return false
        }

        val hologramId = record.hologramId ?: return false

        if (!GlobalModuleAPI.has("voxyholograms")) {
            debug("NPC '${record.id}' hologram refresh skipped: voxyholograms module is not available.")
            return false
        }

        debug("Refreshing hologram '$hologramId' for NPC '${record.id}' to ${describeLocation(hologramLocation(record))}.")

        runCatching {
            GlobalModuleAPI.call(
                "voxyholograms",
                "teleport",
                hologramId,
                hologramLocation(record)
            )
        }

        runCatching {
            GlobalModuleAPI.call("voxyholograms", "refreshVisibility", hologramId)
        }

        return true
    }

    private fun clearHologramInternal(record: VoxynpcRecord, syncPresentation: Boolean = true): Boolean {
        removeHologramEntities(record)
        record.localizedHolograms.clear()

        record.hologramId = null
        record.hologramLines = emptyList()
        record.hologramLinesByLanguage = emptyMap()
        record.hologramOffset = DEFAULT_HOLOGRAM_OFFSET
        debug("NPC '${record.id}' hologram state reset.")

        if (syncPresentation) {
            syncNpcPresentation(record)
        }

        return true
    }

    private fun createInternal(
        name: String,
        location: Location,
        skinName: String?,
        customId: String?,
        spawnDistance: Double,
        despawnDistance: Double,
        hologramLines: List<Any?> = emptyList(),
        hologramLinesByLanguage: Map<String, List<Any?>> = emptyMap(),
        hologramOffset: Double = DEFAULT_HOLOGRAM_OFFSET
    ): String {
        ensureStarted()

        val cleanName = name.trim()
        require(cleanName.isNotBlank()) { "NPC name cannot be blank" }

        val idSource = customId?.trim()?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val id = normalizeId(idSource)
        val cleanSkin = skinName?.trim()?.takeIf { it.isNotBlank() }

        val resolvedSkin = cleanSkin?.let { resolveSkin(it) }
        val profileUuid = UUID.nameUUIDFromBytes(id.toByteArray(StandardCharsets.UTF_8))
        val textureProperties = resolvedSkin?.textureProperties.orEmpty()
        val profile = if (textureProperties.isEmpty()) {
            UserProfile(profileUuid, cleanName)
        } else {
            UserProfile(profileUuid, cleanName, textureProperties)
        }

        return callSyncResult {
            debug(
                "Create requested for NPC '$id': name='$cleanName', location=${describeLocation(location)}, " +
                        "skin=${cleanSkin ?: "none"}, spawn=${formatDistance(spawnDistance)}, " +
                        "despawn=${formatDistance(despawnDistance)}, hologramLines=${hologramLines.size}, " +
                        "localizedLanguages=${hologramLinesByLanguage.keys.joinToString()}, " +
                        "hologramOffset=${formatDistance(hologramOffset)}"
            )

            if (resolvedSkin != null) {
                debug(
                    "NPC '$id' skin resolved from '${cleanSkin}': uuid=${resolvedSkin.uuid}, " +
                            "properties=${resolvedSkin.textureProperties.size}"
                )
            } else if (cleanSkin != null) {
                debug("NPC '$id' skin lookup for '${cleanSkin}' failed or returned no properties.")
            }

            val replaced = removeInternal(id)
            if (replaced) {
                debug("NPC '$id' replaced an existing record before creation.")
            }

            val entityId = nextEntityId()
            debug("NPC '$id' assigned entityId=$entityId and profileUuid=$profileUuid.")
            val npc = NPC(
                profile,
                entityId,
                GameMode.SURVIVAL,
                Component.text(cleanName),
                NamedTextColor.WHITE,
                null,
                null
            )
            npc.setLocation(SpigotConversionUtil.fromBukkitLocation(location))
            debug("NPC '$id' initial PacketEvents location set to ${describeLocation(location)}.")

            val normalizedSpawn = spawnDistance.coerceAtLeast(0.0)
            val normalizedDespawn = despawnDistance.coerceAtLeast(normalizedSpawn)
            if (normalizedSpawn != spawnDistance || normalizedDespawn != despawnDistance) {
                debug(
                    "NPC '$id' visibility distances normalized from spawn=${formatDistance(spawnDistance)}, " +
                            "despawn=${formatDistance(despawnDistance)} to spawn=${formatDistance(normalizedSpawn)}, " +
                            "despawn=${formatDistance(normalizedDespawn)}."
                )
            }

            val record = VoxynpcRecord(
                id = id,
                entityId = entityId,
                profileUuid = profileUuid,
                name = cleanName,
                location = location.clone(),
                skinName = cleanSkin,
                spawnDistance = normalizedSpawn,
                despawnDistance = normalizedDespawn,
                hologramId = null,
                hologramLines = hologramLines.toList(),
                hologramLinesByLanguage = hologramLinesByLanguage.mapValues { it.value.toList() },
                hologramOffset = hologramOffset,
                npc = npc,
                createdAt = System.currentTimeMillis()
            )

            npcsById[id] = record
            npcsByEntityId[entityId] = id

            debug(
                "NPC '$id' created and stored at ${describeLocation(location)} " +
                        "spawn=${formatDistance(normalizedSpawn)} despawn=${formatDistance(normalizedDespawn)}"
            )

            if (hasLocalizedHologram(record)) {
                syncNpcPresentation(record)
            } else if (record.hologramLines.isNotEmpty()) {
                ensureAttachedHologram(record)
            }

            requestVisibilityRefresh(record.id, "created")
            debug("NPC '$id' initial visibility refresh queued.")
            notifyMenus()

            id
        }
    }

    private fun refreshVisibilityInternal() {
        requestFullVisibilityRefresh("manual sweep")
    }

    private fun refreshVisibilityInternal(record: VoxynpcRecord) {
        requestVisibilityRefresh(record.id, "single npc refresh")
    }

    private fun refreshVisibilityInternal(record: VoxynpcRecord, players: List<Player>) {
        if (players.isEmpty()) return

        if (!hasLocalizedHologram(record)) {
            ensureAttachedHologram(record)
        }

        debug(
            "Evaluating NPC '${record.id}' visibility for ${players.size} player(s). " +
                    "spawn=${formatDistance(record.spawnDistance)} " +
                    "despawn=${formatDistance(record.despawnDistance)}"
        )

        players.forEach { player ->
            val loaded = if (requireLoadedUser) {
                userService.getLoaded(player.uniqueId)?.loaded == true
            } else {
                true
            }

            val channel = packetLayer.playerChannel(player) ?: run {
                debug("Skipping '${record.id}' for ${player.name}: packet channel unavailable.")
                return@forEach
            }

            if (!loaded) {
                debug("Skipping '${record.id}' for ${player.name}: user not loaded.")
                if (record.npc.hasSpawned(channel)) {
                    debug("Despawning '${record.id}' from ${player.name}: user not loaded.")
                    record.npc.despawn(channel)
                }
                clearLocalizedHologramForPlayer(record, player)
                return@forEach
            }

            val playerLocation = player.location
            val npcLocation = record.location

            if (
                playerLocation.world == null ||
                npcLocation.world == null ||
                playerLocation.world != npcLocation.world
            ) {
                debug(
                    "World mismatch for '${record.id}' and ${player.name}: " +
                            "player=${playerLocation.world?.name ?: "null"}, " +
                            "npc=${npcLocation.world?.name ?: "null"}"
                )
                if (record.npc.hasSpawned(channel)) {
                    debug("Despawning '${record.id}' from ${player.name}: different world.")
                    record.npc.despawn(channel)
                }
                clearLocalizedHologramForPlayer(record, player)
                return@forEach
            }

            val distanceSquared = playerLocation.distanceSquared(npcLocation)
            val spawnDistanceSquared = record.spawnDistance * record.spawnDistance
            val despawnDistanceSquared = record.despawnDistance * record.despawnDistance
            val shown = record.npc.hasSpawned(channel)
            val distance = sqrt(distanceSquared)
            val dx = playerLocation.x - npcLocation.x
            val dy = playerLocation.y - npcLocation.y
            val dz = playerLocation.z - npcLocation.z
            val insideSpawnArea = distanceSquared <= spawnDistanceSquared
            val outsideDespawnArea = distanceSquared > despawnDistanceSquared

            debug(
                "NPC '${record.id}' vs ${player.name}: " +
                        "distance=${formatDistance(distance)} " +
                        "delta=(${formatDistance(dx)}, ${formatDistance(dy)}, ${formatDistance(dz)}) " +
                        "spawn=${formatDistance(record.spawnDistance)} " +
                        "despawn=${formatDistance(record.despawnDistance)} " +
                        "insideSpawn=$insideSpawnArea outsideDespawn=$outsideDespawnArea shown=$shown"
            )

            when {
                insideSpawnArea && !shown -> {
                    debug("Spawning '${record.id}' for ${player.name}: player is inside spawn area.")
                    record.npc.spawn(channel)
                    applySpawnedNpcPresentation(record, player, channel)
                }

                outsideDespawnArea && shown -> {
                    debug("Despawning '${record.id}' from ${player.name}: player moved outside despawn area.")
                    record.npc.despawn(channel)
                    clearLocalizedHologramForPlayer(record, player)
                }

                shown -> {
                    debug("Keeping '${record.id}' visible for ${player.name}: still within despawn area.")
                    applySpawnedNpcPresentation(record, player, channel)
                }

                else -> {
                    debug("Keeping '${record.id}' hidden for ${player.name}: still outside spawn area.")
                }
            }
        }
    }

    private fun nextEntityId(): Int {
        var candidate = 100_000

        while (npcsByEntityId.containsKey(candidate)) {
            candidate++
        }

        return candidate
    }

    private fun resolveSkin(ownerName: String): ResolvedSkin? {
        val key = ownerName.trim().lowercase(Locale.ROOT)
        skinCache[key]?.let { return it }

        val ownerUuid = runCatching {
            MojangAPIUtil.requestPlayerUUID(ownerName)
        }.getOrNull() ?: return null

        val textureProperties = runCatching {
            MojangAPIUtil.requestPlayerTextureProperties(ownerUuid)
        }.getOrDefault(emptyList())

        val resolved = ResolvedSkin(ownerUuid, textureProperties)
        skinCache[key] = resolved
        return resolved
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
            debug("Start requested, but Voxynpc was already running.")
            return
        }

        debug("Starting Voxynpc service.")

        if (!core.hasPacketEvents()) {
            started.set(false)
            logger.warn("PacketEvents API is not initialized in core. Voxynpc API will stay disabled.")
            debug("Start aborted: PacketEvents API is not initialized in core.")
            return
        }

        try {
            debug("Starting PacketEvents packet layer.")
            packetLayer.start()
            debug("PacketEvents packet layer started.")
        } catch (ex: Throwable) {
            started.set(false)
            logger.error("Failed to start Voxynpc packet layer: ${ex.message}")
            debug("Start failed while booting packet layer: ${ex.message}")
            return
        }

        Bukkit.getPluginManager().registerEvents(this, core)

        debug(
            "Scheduling visibility queue seed '$visibilityTaskName' every ${visibilitySeedInterval.inWholeMilliseconds}ms."
        )
        taskService.runTimerAsync(visibilityTaskName, visibilitySeedInterval, profile = false) {
            requestFullVisibilityRefresh("periodic seed", log = false)
        }

        debug(
            "Scheduling visibility planner '$visibilityPlanTaskName' every ${visibilityPlanInterval.inWholeMilliseconds}ms."
        )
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

        debug("Scheduling visibility applier '$visibilityApplyTaskName' every tick.")
        taskService.runTimerSync(
            name = visibilityApplyTaskName,
            delayTicks = 1L,
            periodTicks = 1L,
            profile = false
        ) {
            drainVisibilityDecisions()
        }

        requestFullVisibilityRefresh("startup", log = false)
        debug("Voxynpc service started.")
        logger.info("Voxynpc started")
    }

    fun stop() {
        if (!started.compareAndSet(true, false)) {
            debug("Stop requested, but Voxynpc was already stopped.")
            return
        }

        debug("Stopping Voxynpc service.")
        taskService.cancel(visibilityTaskName)
        taskService.cancel(visibilityPlanTaskName)
        taskService.cancel(visibilityApplyTaskName)
        debug(
            "Cancelled visibility tasks: '$visibilityTaskName', '$visibilityPlanTaskName', '$visibilityApplyTaskName'."
        )

        runCatching {
            debug("Stopping PacketEvents packet layer.")
            packetLayer.stop()
            debug("PacketEvents packet layer stopped.")
        }

        HandlerList.unregisterAll(this)

        npcsById.keys.toList().forEach { id ->
            debug("Stopping cleanup: removing NPC '$id'.")
            runCatching { removeInternal(id) }
        }

        npcsById.clear()
        npcsByEntityId.clear()
        skinCache.clear()
        visibilityRefreshQueue.clear()
        visibilityRefreshQueued.clear()
        visibilityDecisionQueue.clear()
        visibilityDecisionQueued.clear()
        visibilityDecisionByKey.clear()
        visibilityDesiredState.clear()
        visibilityPlanningRunning.set(false)

        debug("Voxynpc service stopped.")
        logger.info("Voxynpc stopped")
    }

    override fun call(method: String, vararg args: Any?): Any? {
        debug("API call received: method='$method', args=${args.size}.")
        return when (method) {
            "handleInteract" -> {
                require(args.size == 2) {
                    "handleInteract expects entityId and playerUuid"
                }

                handleInteract(
                    args[0] as Int,
                    args[1] as UUID
                )
            }

            "isStarted" -> isStarted()
            "isHologramBackendReady" -> isHologramBackendReady()
            "getAnimationNames" -> getAnimationNames()
            "create" -> dispatchCreate(args)
            "createId" -> dispatchCreateId(args)
            "createWithHologram" -> dispatchCreateWithHologram(args)
            "createIdWithHologram" -> dispatchCreateIdWithHologram(args)
            "createWithLocalizedHologram" -> dispatchCreateWithLocalizedHologram(args)
            "createIdWithLocalizedHologram" -> dispatchCreateIdWithLocalizedHologram(args)
            "updateLocalizedHologram" -> dispatchUpdateLocalizedHologram(args)
            "attachHologram" -> dispatchAttachHologram(args)
            "refreshVisibility" -> dispatchRefreshVisibility(args)

            else -> ReflectAPI(this).call(method, *args)
        }
    }

    private fun toDouble(value: Any?): Double {
        return when (value) {
            is Number -> value.toDouble()
            else -> error("Expected a numeric value, got ${value?.javaClass?.name ?: "null"}")
        }
    }

    private fun toLocalizedHologramLines(value: Any?): Map<String, List<Any?>> {
        val raw = value as? Map<*, *> ?: error("Expected a language map, got ${value?.javaClass?.name ?: "null"}")
        return raw.entries
            .mapNotNull { (language, lines) ->
                val key = language?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val valueList = when (lines) {
                    is List<*> -> lines.toList()
                    is Array<*> -> lines.toList()
                    is Iterable<*> -> lines.toList()
                    null -> emptyList()
                    else -> listOf(lines)
                }
                key to valueList.mapNotNull { it }
            }
            .toMap()
    }

    private fun dispatchCreate(args: Array<out Any?>): Any? {
        return when (args.size) {
            2 -> {
                debug("Dispatching create(name, location).")
                create(args[0] as String, args[1] as Location)
            }

            3 -> {
                debug("Dispatching create(name, location, skinName).")
                create(args[0] as String, args[1] as Location, args[2] as String?)
            }

            4 -> {
                debug("Dispatching create(name, location, spawnDistance, despawnDistance).")
                create(
                    args[0] as String,
                    args[1] as Location,
                    toDouble(args[2]),
                    toDouble(args[3])
                )
            }

            5 -> {
                debug("Dispatching create(name, location, skinName, spawnDistance, despawnDistance).")
                create(
                    args[0] as String,
                    args[1] as Location,
                    args[2] as String?,
                    toDouble(args[3]),
                    toDouble(args[4])
                )
            }

            else -> {
                debug("No create overload matched ${args.size} argument(s).")
                null
            }
        }
    }

    private fun dispatchCreateId(args: Array<out Any?>): Any? {
        return when (args.size) {
            3 -> {
                debug("Dispatching createId(customId, name, location).")
                createId(args[0] as String, args[1] as String, args[2] as Location)
            }

            4 -> {
                debug("Dispatching createId(customId, name, location, skinName).")
                createId(args[0] as String, args[1] as String, args[2] as Location, args[3] as String?)
            }

            5 -> {
                debug("Dispatching createId(customId, name, location, spawnDistance, despawnDistance).")
                createId(
                    args[0] as String,
                    args[1] as String,
                    args[2] as Location,
                    toDouble(args[3]),
                    toDouble(args[4])
                )
            }

            6 -> {
                debug("Dispatching createId(customId, name, location, skinName, spawnDistance, despawnDistance).")
                createId(
                    args[0] as String,
                    args[1] as String,
                    args[2] as Location,
                    args[3] as String?,
                    toDouble(args[4]),
                    toDouble(args[5])
                )
            }

            else -> {
                debug("No createId overload matched ${args.size} argument(s).")
                null
            }
        }
    }

    private fun dispatchCreateWithHologram(args: Array<out Any?>): Any? {
        return when (args.size) {
            3 -> {
                debug("Dispatching createWithHologram(name, location, lines).")
                createWithHologram(
                    args[0] as String,
                    args[1] as Location,
                    args[2] as List<Any?>
                )
            }

            4 -> {
                debug("Dispatching createWithHologram(name, location, lines, spawnDistance).")
                createWithHologram(
                    args[0] as String,
                    args[1] as Location,
                    args[2] as List<Any?>,
                    toDouble(args[3])
                )
            }

            5 -> {
                debug("Dispatching createWithHologram(name, location, lines, spawnDistance, despawnDistance).")
                createWithHologram(
                    args[0] as String,
                    args[1] as Location,
                    args[2] as List<Any?>,
                    toDouble(args[3]),
                    toDouble(args[4])
                )
            }

            6 -> {
                debug("Dispatching createWithHologram(name, location, lines, spawnDistance, despawnDistance, hologramOffset).")
                createWithHologram(
                    args[0] as String,
                    args[1] as Location,
                    args[2] as List<Any?>,
                    toDouble(args[3]),
                    toDouble(args[4]),
                    toDouble(args[5])
                )
            }

            else -> {
                debug("No createWithHologram overload matched ${args.size} argument(s).")
                null
            }
        }
    }

    private fun dispatchCreateIdWithHologram(args: Array<out Any?>): Any? {
        return when (args.size) {
            4 -> {
                debug("Dispatching createIdWithHologram(customId, name, location, lines).")
                createIdWithHologram(
                    args[0] as String,
                    args[1] as String,
                    args[2] as Location,
                    args[3] as List<Any?>
                )
            }

            5 -> {
                debug("Dispatching createIdWithHologram(customId, name, location, lines, spawnDistance).")
                createIdWithHologram(
                    args[0] as String,
                    args[1] as String,
                    args[2] as Location,
                    args[3] as List<Any?>,
                    toDouble(args[4])
                )
            }

            6 -> {
                debug("Dispatching createIdWithHologram(customId, name, location, lines, spawnDistance, despawnDistance).")
                createIdWithHologram(
                    args[0] as String,
                    args[1] as String,
                    args[2] as Location,
                    args[3] as List<Any?>,
                    toDouble(args[4]),
                    toDouble(args[5])
                )
            }

            7 -> {
                debug("Dispatching createIdWithHologram(customId, name, location, lines, spawnDistance, despawnDistance, hologramOffset).")
                createIdWithHologram(
                    args[0] as String,
                    args[1] as String,
                    args[2] as Location,
                    args[3] as List<Any?>,
                    toDouble(args[4]),
                    toDouble(args[5]),
                    toDouble(args[6])
                )
            }

            else -> {
                debug("No createIdWithHologram overload matched ${args.size} argument(s).")
                null
            }
        }
    }

    private fun dispatchCreateWithLocalizedHologram(args: Array<out Any?>): Any? {
        return when (args.size) {
            3 -> {
                debug("Dispatching createWithLocalizedHologram(name, location, linesByLanguage).")
                createWithLocalizedHologram(
                    args[0] as String,
                    args[1] as Location,
                    toLocalizedHologramLines(args[2])
                )
            }

            4 -> {
                debug("Dispatching createWithLocalizedHologram(name, location, linesByLanguage, spawnDistance).")
                createWithLocalizedHologram(
                    args[0] as String,
                    args[1] as Location,
                    toLocalizedHologramLines(args[2]),
                    toDouble(args[3])
                )
            }

            5 -> {
                debug("Dispatching createWithLocalizedHologram(name, location, linesByLanguage, spawnDistance, despawnDistance).")
                createWithLocalizedHologram(
                    args[0] as String,
                    args[1] as Location,
                    toLocalizedHologramLines(args[2]),
                    toDouble(args[3]),
                    toDouble(args[4])
                )
            }

            6 -> {
                debug("Dispatching createWithLocalizedHologram(name, location, linesByLanguage, spawnDistance, despawnDistance, hologramOffset).")
                createWithLocalizedHologram(
                    args[0] as String,
                    args[1] as Location,
                    toLocalizedHologramLines(args[2]),
                    toDouble(args[3]),
                    toDouble(args[4]),
                    toDouble(args[5])
                )
            }

            else -> {
                debug("No createWithLocalizedHologram overload matched ${args.size} argument(s).")
                null
            }
        }
    }

    private fun dispatchCreateIdWithLocalizedHologram(args: Array<out Any?>): Any? {
        return when (args.size) {
            4 -> {
                debug("Dispatching createIdWithLocalizedHologram(customId, name, location, linesByLanguage).")
                createIdWithLocalizedHologram(
                    args[0] as String,
                    args[1] as String,
                    args[2] as Location,
                    toLocalizedHologramLines(args[3])
                )
            }

            5 -> {
                debug("Dispatching createIdWithLocalizedHologram(customId, name, location, linesByLanguage, spawnDistance).")
                createIdWithLocalizedHologram(
                    args[0] as String,
                    args[1] as String,
                    args[2] as Location,
                    toLocalizedHologramLines(args[3]),
                    toDouble(args[4])
                )
            }

            6 -> {
                debug("Dispatching createIdWithLocalizedHologram(customId, name, location, linesByLanguage, spawnDistance, despawnDistance).")
                createIdWithLocalizedHologram(
                    args[0] as String,
                    args[1] as String,
                    args[2] as Location,
                    toLocalizedHologramLines(args[3]),
                    toDouble(args[4]),
                    toDouble(args[5])
                )
            }

            7 -> {
                debug("Dispatching createIdWithLocalizedHologram(customId, name, location, linesByLanguage, spawnDistance, despawnDistance, hologramOffset).")
                createIdWithLocalizedHologram(
                    args[0] as String,
                    args[1] as String,
                    args[2] as Location,
                    toLocalizedHologramLines(args[3]),
                    toDouble(args[4]),
                    toDouble(args[5]),
                    toDouble(args[6])
                )
            }

            else -> {
                debug("No createIdWithLocalizedHologram overload matched ${args.size} argument(s).")
                null
            }
        }
    }

    private fun dispatchUpdateLocalizedHologram(args: Array<out Any?>): Any? {
        return when (args.size) {
            2 -> {
                debug("Dispatching updateLocalizedHologram(id, linesByLanguage).")
                updateLocalizedHologram(
                    args[0] as String,
                    toLocalizedHologramLines(args[1])
                )
            }

            3 -> {
                debug("Dispatching updateLocalizedHologram(id, linesByLanguage, hologramOffset).")
                updateLocalizedHologram(
                    args[0] as String,
                    toLocalizedHologramLines(args[1]),
                    toDouble(args[2])
                )
            }

            else -> {
                debug("No updateLocalizedHologram overload matched ${args.size} argument(s).")
                null
            }
        }
    }

    private fun dispatchAttachHologram(args: Array<out Any?>): Any? {
        return when (args.size) {
            2 -> {
                debug("Dispatching attachHologram(id, lines).")
                attachHologram(
                    args[0] as String,
                    args[1] as List<Any?>
                )
            }

            3 -> {
                debug("Dispatching attachHologram(id, lines, hologramOffset).")
                attachHologram(
                    args[0] as String,
                    args[1] as List<Any?>,
                    toDouble(args[2])
                )
            }

            else -> {
                debug("No attachHologram overload matched ${args.size} argument(s).")
                null
            }
        }
    }

    private fun dispatchRefreshVisibility(args: Array<out Any?>): Any? {
        return when (args.size) {
            0 -> {
                debug("Dispatching refreshVisibility().")
                refreshVisibility()
            }

            1 -> {
                debug("Dispatching refreshVisibility(id).")
                refreshVisibility(args[0] as String)
            }

            else -> {
                debug("No refreshVisibility overload matched ${args.size} argument(s).")
                null
            }
        }
    }

    fun isStarted(): Boolean = started.get()

    fun isDebugEnabled(): Boolean = debugEnabled.get()

    fun setDebugEnabled(value: Boolean): Boolean {
        debug("Debug flag changed from ${debugEnabled.get()} to $value.")
        debugEnabled.set(value)
        notifyMenus()
        return value
    }

    fun toggleDebug(): Boolean {
        while (true) {
            val current = debugEnabled.get()
            val next = !current

            if (debugEnabled.compareAndSet(current, next)) {
                debug("Debug flag toggled from $current to $next.")
                notifyMenus()
                return next
            }
        }
    }

    fun count(): Int {
        return npcsById.size
    }

    fun create(name: String, location: Location): String {
        return createInternal(
            name = name,
            location = location,
            skinName = null,
            customId = null,
            spawnDistance = DEFAULT_SPAWN_DISTANCE,
            despawnDistance = DEFAULT_DESPAWN_DISTANCE
        )
    }

    fun create(name: String, location: Location, skinName: String?): String {
        return createInternal(
            name = name,
            location = location,
            skinName = skinName,
            customId = null,
            spawnDistance = DEFAULT_SPAWN_DISTANCE,
            despawnDistance = DEFAULT_DESPAWN_DISTANCE
        )
    }

    fun create(name: String, location: Location, spawnDistance: Double, despawnDistance: Double): String {
        return createInternal(
            name = name,
            location = location,
            skinName = null,
            customId = null,
            spawnDistance = spawnDistance,
            despawnDistance = despawnDistance
        )
    }

    fun create(
        name: String,
        location: Location,
        skinName: String?,
        spawnDistance: Double,
        despawnDistance: Double
    ): String {
        return createInternal(
            name = name,
            location = location,
            skinName = skinName,
            customId = null,
            spawnDistance = spawnDistance,
            despawnDistance = despawnDistance
        )
    }

    fun createId(customId: String, name: String, location: Location): String {
        return createInternal(
            name = name,
            location = location,
            skinName = null,
            customId = customId,
            spawnDistance = DEFAULT_SPAWN_DISTANCE,
            despawnDistance = DEFAULT_DESPAWN_DISTANCE
        )
    }

    fun createId(customId: String, name: String, location: Location, skinName: String?): String {
        return createInternal(
            name = name,
            location = location,
            skinName = skinName,
            customId = customId,
            spawnDistance = DEFAULT_SPAWN_DISTANCE,
            despawnDistance = DEFAULT_DESPAWN_DISTANCE
        )
    }

    fun createId(
        customId: String,
        name: String,
        location: Location,
        spawnDistance: Double,
        despawnDistance: Double
    ): String {
        return createInternal(
            name = name,
            location = location,
            skinName = null,
            customId = customId,
            spawnDistance = spawnDistance,
            despawnDistance = despawnDistance
        )
    }

    fun createId(
        customId: String,
        name: String,
        location: Location,
        skinName: String?,
        spawnDistance: Double,
        despawnDistance: Double
    ): String {
        return createInternal(
            name = name,
            location = location,
            skinName = skinName,
            customId = customId,
            spawnDistance = spawnDistance,
            despawnDistance = despawnDistance
        )
    }

    fun createWithHologram(
        name: String,
        location: Location,
        lines: List<Any?>,
        spawnDistance: Double = DEFAULT_SPAWN_DISTANCE,
        despawnDistance: Double = DEFAULT_DESPAWN_DISTANCE,
        hologramOffset: Double = DEFAULT_HOLOGRAM_OFFSET
    ): String {
        return createInternal(
            name = name,
            location = location,
            skinName = null,
            customId = null,
            spawnDistance = spawnDistance,
            despawnDistance = despawnDistance,
            hologramLines = lines,
            hologramOffset = hologramOffset
        )
    }

    fun createWithLocalizedHologram(
        name: String,
        location: Location,
        linesByLanguage: Map<String, List<Any?>>,
        spawnDistance: Double = DEFAULT_SPAWN_DISTANCE,
        despawnDistance: Double = DEFAULT_DESPAWN_DISTANCE,
        hologramOffset: Double = DEFAULT_HOLOGRAM_OFFSET
    ): String {
        val normalizedLines = normalizeLocalizedHologramLines(linesByLanguage)
        val fallbackLines = normalizedLines.values.firstOrNull().orEmpty()

        return createInternal(
            name = name,
            location = location,
            skinName = null,
            customId = null,
            spawnDistance = spawnDistance,
            despawnDistance = despawnDistance,
            hologramLines = fallbackLines,
            hologramLinesByLanguage = normalizedLines,
            hologramOffset = hologramOffset
        )
    }

    fun createIdWithHologram(
        customId: String,
        name: String,
        location: Location,
        lines: List<Any?>,
        spawnDistance: Double = DEFAULT_SPAWN_DISTANCE,
        despawnDistance: Double = DEFAULT_DESPAWN_DISTANCE,
        hologramOffset: Double = DEFAULT_HOLOGRAM_OFFSET
    ): String {
        return createInternal(
            name = name,
            location = location,
            skinName = null,
            customId = customId,
            spawnDistance = spawnDistance,
            despawnDistance = despawnDistance,
            hologramLines = lines,
            hologramOffset = hologramOffset
        )
    }

    fun createIdWithLocalizedHologram(
        customId: String,
        name: String,
        location: Location,
        linesByLanguage: Map<String, List<Any?>>,
        spawnDistance: Double = DEFAULT_SPAWN_DISTANCE,
        despawnDistance: Double = DEFAULT_DESPAWN_DISTANCE,
        hologramOffset: Double = DEFAULT_HOLOGRAM_OFFSET
    ): String {
        val normalizedLines = normalizeLocalizedHologramLines(linesByLanguage)
        val fallbackLines = normalizedLines.values.firstOrNull().orEmpty()

        return createInternal(
            name = name,
            location = location,
            skinName = null,
            customId = customId,
            spawnDistance = spawnDistance,
            despawnDistance = despawnDistance,
            hologramLines = fallbackLines,
            hologramLinesByLanguage = normalizedLines,
            hologramOffset = hologramOffset
        )
    }

    private fun normalizeLocalizedHologramLines(linesByLanguage: Map<String, List<Any?>>): Map<String, List<Any?>> {
        return linesByLanguage.entries
            .mapNotNull { (language, rawLines) ->
                val normalizedLanguage = normalizeLanguageCode(language)
                val normalizedLines = rawLines.mapNotNull { it }
                if (normalizedLanguage.isBlank() || normalizedLines.isEmpty()) {
                    null
                } else {
                    normalizedLanguage to normalizedLines
                }
            }
            .toMap()
    }

    fun attachHologram(id: String, lines: List<Any?>, hologramOffset: Double = DEFAULT_HOLOGRAM_OFFSET): Boolean {
        ensureStarted()

        return callSyncResult {
            val record = npcsById[normalizeId(id)] ?: return@callSyncResult false
            attachHologramInternal(record, lines, hologramOffset)
        }
    }

    private fun attachHologramInternal(
        record: VoxynpcRecord,
        lines: List<Any?>,
        hologramOffset: Double = DEFAULT_HOLOGRAM_OFFSET
    ): Boolean {
        if (record.hologramId != null || record.localizedHolograms.isNotEmpty() || hasLocalizedHologram(record)) {
            if (lines.isEmpty()) {
                debug("NPC '${record.id}' already has hologram '${record.hologramId}', clearing it.")
                clearHologramInternal(record)
                return true
            }

            debug("NPC '${record.id}' already has hologram '${record.hologramId}', clearing before re-attaching.")
            clearHologramInternal(record, syncPresentation = false)
        }

        record.hologramLines = lines.toList()
        record.hologramLinesByLanguage = emptyMap()
        record.hologramOffset = hologramOffset
        debug(
            "NPC '${record.id}' hologram lines updated to ${record.hologramLines.size} line(s) with " +
                    "offset=${formatDistance(record.hologramOffset)}."
        )

        if (record.hologramLines.isEmpty()) {
            debug("NPC '${record.id}' hologram attach skipped because the line list is empty.")
            syncNpcPresentation(record)
            return true
        }

        debug("NPC '${record.id}' hologram attach will create or reuse a live hologram instance.")
        val attached = ensureAttachedHologram(record)

        if (!attached) {
            syncNpcPresentation(record)
        }

        return attached
    }

    fun clearHologram(id: String): Boolean {
        ensureStarted()

        return callSyncResult {
            val record = npcsById[normalizeId(id)] ?: return@callSyncResult false
            debug("Clearing hologram from NPC '${record.id}'.")
            clearHologramInternal(record)
        }
    }

    fun updateLocalizedHologram(
        id: String,
        linesByLanguage: Map<String, List<Any?>>,
        hologramOffset: Double = DEFAULT_HOLOGRAM_OFFSET
    ): Boolean {
        ensureStarted()

        return callSyncResult {
            val record = npcsById[normalizeId(id)] ?: return@callSyncResult false
            val normalizedLines = normalizeLocalizedHologramLines(linesByLanguage)

            debug(
                "Localized hologram update requested for NPC '${record.id}': " +
                        "languages=${normalizedLines.keys.joinToString()}, offset=${formatDistance(hologramOffset)}"
            )

            removeHologramEntities(record)
            record.hologramId = null
            record.localizedHolograms.clear()
            record.hologramLinesByLanguage = normalizedLines
            record.hologramLines = normalizedLines.values.firstOrNull().orEmpty()
            record.hologramOffset = hologramOffset

            if (normalizedLines.isEmpty()) {
                syncNpcPresentation(record)
                return@callSyncResult true
            }

            syncNpcPresentation(record)
            spawnedViewerChannels(record).forEach { (player, _) ->
                syncLocalizedHologram(record, player, updateLocation = true)
            }

            true
        }
    }

    fun hasHologram(id: String): Boolean {
        val record = npcsById[normalizeId(id)] ?: return false
        return record.hologramId != null
    }

    fun getSpawnDistance(id: String): Double? {
        return npcsById[normalizeId(id)]?.spawnDistance
    }

    fun getDespawnDistance(id: String): Double? {
        return npcsById[normalizeId(id)]?.despawnDistance
    }

    fun setVisibilityDistances(id: String, spawnDistance: Double, despawnDistance: Double): Boolean {
        ensureStarted()

        return callSyncResult {
            val record = npcsById[normalizeId(id)] ?: return@callSyncResult false
            val previousSpawn = record.spawnDistance
            val previousDespawn = record.despawnDistance
            record.spawnDistance = spawnDistance.coerceAtLeast(0.0)
            record.despawnDistance = despawnDistance.coerceAtLeast(record.spawnDistance)

            if (hasLocalizedHologram(record)) {
                refreshAttachedHologram(record)
            } else if (ensureAttachedHologram(record) && record.hologramId != null && GlobalModuleAPI.has("voxyholograms")) {
                runCatching {
                    GlobalModuleAPI.call(
                        "voxyholograms",
                        "setVisibilityDistances",
                        record.hologramId,
                        record.spawnDistance,
                        record.despawnDistance
                    )
                }
            }

            debug(
                "Visibility distances updated for '${record.id}': " +
                        "spawn ${formatDistance(previousSpawn)} -> ${formatDistance(record.spawnDistance)}, " +
                        "despawn ${formatDistance(previousDespawn)} -> ${formatDistance(record.despawnDistance)}"
            )
            refreshVisibilityInternal(record)
            true
        }
    }

    fun remove(id: String): Boolean {
        ensureStarted()

        return callSyncResult {
            debug("Delete requested for NPC '${normalizeId(id)}'.")
            removeInternal(id)
        }
    }

    fun exists(id: String): Boolean {
        return npcsById.containsKey(normalizeId(id))
    }

    fun get(id: String): VoxynpcSnapshot? {
        return npcsById[normalizeId(id)]?.snapshot()
    }

    fun getEntityId(id: String): Int? {
        return npcsById[normalizeId(id)]?.entityId
    }

    fun getName(id: String): String? {
        return npcsById[normalizeId(id)]?.name
    }

    fun getLocation(id: String): Location? {
        return npcsById[normalizeId(id)]?.location?.clone()
    }

    fun getSkinName(id: String): String? {
        return npcsById[normalizeId(id)]?.skinName
    }

    fun list(): List<String> {
        return npcsById.keys.sorted()
    }

    fun show(id: String, player: Player): Boolean {
        ensureStarted()

        return callSyncResult {
            val record = npcsById[normalizeId(id)] ?: return@callSyncResult false
            debug("Spawn requested for NPC '${record.id}' to ${player.name}.")
            showInternal(record, player)
        }
    }

    fun spawn(id: String, player: Player): Boolean = show(id, player)

    fun hide(id: String, player: Player): Boolean {
        ensureStarted()

        return callSyncResult {
            val record = npcsById[normalizeId(id)] ?: return@callSyncResult false
            debug("Unspawn requested for NPC '${record.id}' from ${player.name}.")
            hideInternal(record, player)
        }
    }

    fun despawn(id: String, player: Player): Boolean = hide(id, player)

    fun showAll(id: String): Int {
        ensureStarted()

        return callSyncResult {
            val record = npcsById[normalizeId(id)] ?: return@callSyncResult 0
            val players = Bukkit.getOnlinePlayers().toList()
            debug("Spawn-all requested for NPC '${record.id}' to ${players.size} player(s).")
            players.count { player ->
                showInternal(record, player)
            }
        }
    }

    fun hideAll(id: String): Int {
        ensureStarted()

        return callSyncResult {
            val record = npcsById[normalizeId(id)] ?: return@callSyncResult 0
            val players = Bukkit.getOnlinePlayers().toList()
            debug("Unspawn-all requested for NPC '${record.id}' from ${players.size} player(s).")
            players.count { player ->
                hideInternal(record, player)
            }
        }
    }

    fun refreshVisibility(): Int {
        ensureStarted()

        return callSyncResult {
            debug("Full visibility refresh requested for ${npcsById.size} NPC(s).")
            refreshVisibilityInternal()
            npcsById.size
        }
    }

    fun refreshVisibility(id: String): Boolean {
        ensureStarted()

        return callSyncResult {
            val record = npcsById[normalizeId(id)] ?: return@callSyncResult false
            debug("Visibility refresh requested for NPC '${record.id}'.")
            refreshVisibilityInternal(record)
            true
        }
    }

    fun teleport(id: String, location: Location): Boolean {
        ensureStarted()

        return callSyncResult {
            val record = npcsById[normalizeId(id)] ?: return@callSyncResult false
            debug(
                "Teleport requested for NPC '${record.id}': ${describeLocation(record.location)} -> ${describeLocation(location)}."
            )
            record.location = location.clone()
            record.npc.teleport(SpigotConversionUtil.fromBukkitLocation(location))
            refreshAttachedHologram(record)
            refreshVisibilityInternal(record)
            true
        }
    }

    fun rename(id: String, name: String): Boolean {
        ensureStarted()

        val cleanName = name.trim()
        if (cleanName.isBlank()) return false

        return callSyncResult {
            val record = npcsById[normalizeId(id)] ?: return@callSyncResult false
            debug("Rename requested for NPC '${record.id}': '${record.name}' -> '$cleanName'.")
            record.name = cleanName
            record.npc.profile.setName(cleanName)
            syncNpcPresentation(record)
            true
        }
    }

    fun setSkin(id: String, skinName: String?): Boolean {
        ensureStarted()

        val cleanSkin = skinName?.trim()?.takeIf { it.isNotBlank() }

        return callSyncResult {
            val record = npcsById[normalizeId(id)] ?: return@callSyncResult false

            if (cleanSkin == null) {
                debug("Clearing skin from NPC '${record.id}'.")
                record.skinName = null
                record.npc.changeSkin(record.profileUuid, emptyList())
                return@callSyncResult true
            }

            debug("Applying skin '$cleanSkin' to NPC '${record.id}'.")
            val resolved = resolveSkin(cleanSkin) ?: run {
                debug("Skin '$cleanSkin' could not be resolved for NPC '${record.id}'.")
                return@callSyncResult false
            }
            record.skinName = cleanSkin
            record.npc.changeSkin(resolved.uuid, resolved.textureProperties)
            debug(
                "Skin '$cleanSkin' applied to NPC '${record.id}' with uuid=${resolved.uuid} and " +
                        "${resolved.textureProperties.size} texture property/properties."
            )
            true
        }
    }

    fun clearSkin(id: String): Boolean {
        return setSkin(id, null)
    }

    fun equip(
        id: String,
        helmet: ItemStack?,
        chestplate: ItemStack?,
        leggings: ItemStack?,
        boots: ItemStack?,
        handItem: ItemStack?
    ): Boolean {
        ensureStarted()

        return callSyncResult {
            val record = npcsById[normalizeId(id)] ?: return@callSyncResult false

            debug(
                "Equipment update requested for NPC '${record.id}': " +
                        "helmet=${helmet != null}, chestplate=${chestplate != null}, " +
                        "leggings=${leggings != null}, boots=${boots != null}, hand=${handItem != null}."
            )

            if (helmet != null) record.npc.setHelmet(SpigotConversionUtil.fromBukkitItemStack(helmet))
            if (chestplate != null) record.npc.setChestplate(SpigotConversionUtil.fromBukkitItemStack(chestplate))
            if (leggings != null) record.npc.setLeggings(SpigotConversionUtil.fromBukkitItemStack(leggings))
            if (boots != null) record.npc.setBoots(SpigotConversionUtil.fromBukkitItemStack(boots))
            if (handItem != null) record.npc.setMainHand(SpigotConversionUtil.fromBukkitItemStack(handItem))

            record.npc.updateEquipment()
            debug("Equipment update finished for NPC '${record.id}'.")
            true
        }
    }

    fun onInteract(id: String, handler: ((Player) -> Unit)?): Boolean {
        ensureStarted()

        if (handler == null) return false

        val record = npcsById[normalizeId(id)] ?: return false
        record.interactHandlers.add(handler)
        debug("Interact handler registered for NPC '${record.id}'. Total handlers=${record.interactHandlers.size}.")
        return true
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    fun handleQuit(event: PlayerQuitEvent) {
        clearPendingVisibilityForPlayer(event.player.uniqueId)
        clearLocalizedHologramsForPlayer(event.player)
    }

    fun clearInteractHandlers(id: String): Int {
        ensureStarted()

        val record = npcsById[normalizeId(id)] ?: return 0
        val count = record.interactHandlers.size
        record.interactHandlers.clear()
        debug("Cleared $count interact handler(s) from NPC '${record.id}'.")
        return count
    }

    internal fun handleInteract(entityId: Int, playerUuid: UUID): Boolean {
        if (!started.get()) {
            debug("Ignoring interact packet for entityId=$entityId because Voxynpc is not started.")
            return false
        }

        val id = npcsByEntityId[entityId] ?: run {
            debug("Ignoring interact packet for entityId=$entityId because no NPC is registered.")
            return false
        }
        val record = npcsById[id] ?: run {
            debug("Ignoring interact packet for entityId=$entityId because record '$id' is missing.")
            return false
        }

        if (record.interactHandlers.isEmpty()) {
            debug("NPC '${record.id}' received interaction from player=$playerUuid but has no handlers.")
            return true
        }

        debug(
            "NPC '${record.id}' received interaction from player=$playerUuid with ${record.interactHandlers.size} handler(s)."
        )

        core.server.scheduler.runTask(core, Runnable {
            val player = Bukkit.getPlayer(playerUuid) ?: run {
                debug("Interaction for NPC '${record.id}' skipped because player=$playerUuid is offline.")
                return@Runnable
            }

            debug("NPC '${record.id}' interacted by ${player.name}.")

            record.interactHandlers.forEach { handler ->
                runCatching {
                    handler(player)
                }.onFailure { ex ->
                    logger.error("NPC '${record.id}' interact handler failed: ${ex.message}")
                }
            }
        })

        return true
    }

    private fun removeInternal(id: String): Boolean {
        val key = normalizeId(id)
        val record = npcsById.remove(key) ?: return false

        debug("Deleting NPC '${record.id}'.")

        clearPendingVisibilityForNpc(record.id)
        npcsByEntityId.remove(record.entityId)
        clearHologramInternal(record, syncPresentation = false)
        debug("Despawning NPC '${record.id}' from all viewers.")
        runCatching { record.npc.despawnAll() }
        debug("NPC '${record.id}' despawned from all viewers.")
        notifyMenus()
        return true
    }

    private fun showInternal(record: VoxynpcRecord, player: Player): Boolean {
        val channel = packetLayer.playerChannel(player) ?: run {
            debug("Cannot show NPC '${record.id}' to ${player.name}: packet channel unavailable.")
            return false
        }

        if (record.npc.hasSpawned(channel)) {
            debug("NPC '${record.id}' is already visible to ${player.name}.")
            applySpawnedNpcPresentation(record, player, channel)
            return true
        }

        debug("Spawning NPC '${record.id}' to ${player.name}.")
        record.npc.spawn(channel)
        applySpawnedNpcPresentation(record, player, channel)
        debug("NPC '${record.id}' spawned for ${player.name}.")
        return true
    }

    private fun hideInternal(record: VoxynpcRecord, player: Player): Boolean {
        val channel = packetLayer.playerChannel(player) ?: run {
            debug("Cannot hide NPC '${record.id}' from ${player.name}: packet channel unavailable.")
            clearLocalizedHologramForPlayer(record, player)
            return false
        }

        if (!record.npc.hasSpawned(channel)) {
            debug("NPC '${record.id}' is already hidden from ${player.name}.")
            clearLocalizedHologramForPlayer(record, player)
            return true
        }

        debug("Unspawning NPC '${record.id}' from ${player.name}.")
        record.npc.despawn(channel)
        clearLocalizedHologramForPlayer(record, player)
        debug("NPC '${record.id}' unspawned for ${player.name}.")
        return true
    }

}
