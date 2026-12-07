package net.lazz.modules.voxynpc.model

import com.github.retrooper.packetevents.protocol.npc.NPC
import org.bukkit.Location
import org.bukkit.entity.Player
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ConcurrentHashMap

data class VoxynpcSnapshot(
    val id: String,
    val entityId: Int,
    val profileUuid: UUID,
    val name: String,
    val location: Location,
    val skinName: String?,
    val spawnDistance: Double,
    val despawnDistance: Double,
    val hologramId: String?,
    val hologramLines: List<Any?>,
    val hologramLinesByLanguage: Map<String, List<Any?>>,
    val hologramOffset: Double,
    val localizedHologramCount: Int,
    val createdAt: Long,
    val interactHandlerCount: Int
)

internal data class LocalizedHologramState(
    val hologramId: String,
    val language: String
)

internal data class VoxynpcRecord(
    val id: String,
    val entityId: Int,
    val profileUuid: UUID,
    var name: String,
    var location: Location,
    var skinName: String?,
    var spawnDistance: Double,
    var despawnDistance: Double,
    var hologramId: String?,
    var hologramLines: List<Any?>,
    var hologramLinesByLanguage: Map<String, List<Any?>>,
    var hologramOffset: Double,
    val npc: NPC,
    val createdAt: Long,
    val localizedHolograms: ConcurrentHashMap<UUID, LocalizedHologramState> = ConcurrentHashMap(),
    val interactHandlers: CopyOnWriteArrayList<(Player) -> Unit> = CopyOnWriteArrayList()
) {
    fun snapshot(): VoxynpcSnapshot {
        return VoxynpcSnapshot(
            id = id,
            entityId = entityId,
            profileUuid = profileUuid,
            name = name,
            location = location.clone(),
            skinName = skinName,
            spawnDistance = spawnDistance,
            despawnDistance = despawnDistance,
            hologramId = hologramId,
            hologramLines = hologramLines.toList(),
            hologramLinesByLanguage = hologramLinesByLanguage.mapValues { it.value.toList() },
            hologramOffset = hologramOffset,
            localizedHologramCount = localizedHolograms.size,
            createdAt = createdAt,
            interactHandlerCount = interactHandlers.size
        )
    }
}
