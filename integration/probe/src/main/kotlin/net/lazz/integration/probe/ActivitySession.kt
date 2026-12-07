package net.lazz.integration.probe

import net.lazz.core.Core
import org.bukkit.NamespacedKey
import org.bukkit.World
import org.bukkit.entity.EntityType
import org.bukkit.persistence.PersistentDataType

/**
 * Integration-only activity fixture: force-loads chunks and spawns tagged entities so
 * the harness can reload modules while the world is active and verify that module-owned
 * resources (chunk tickets and entities) are released on unload.
 */
class ActivitySession(private val plugin: Core) : AutoCloseable {

    private val key = NamespacedKey(plugin, "lazzprobe_activity")
    private var world: World? = null
    private val chunks = LinkedHashSet<Pair<Int, Int>>()
    private val entities = LinkedHashSet<java.util.UUID>()

    private fun world(): World {
        return world ?: run {
            val selected = plugin.server.worlds
                .firstOrNull { it.environment == World.Environment.NORMAL }
                ?: plugin.server.worlds.first()
            world = selected
            selected
        }
    }

    fun start(generation: Int): String {
        val world = world()
        val origin = world.spawnLocation
        val baseChunkX = origin.blockX shr 4
        val baseChunkZ = origin.blockZ shr 4

        for (dx in -2..2) {
            for (dz in -2..2) {
                val chunkX = baseChunkX + dx
                val chunkZ = baseChunkZ + dz
                world.getChunkAt(chunkX, chunkZ)
                world.setChunkForceLoaded(chunkX, chunkZ, true)
                chunks += chunkX to chunkZ
            }
        }

        // Remove entities left by a previous run so the scenario is repeatable.
        tagged(world).forEach { it.remove() }
        entities.clear()

        for (i in 0 until 8) {
            val location = world.getBlockAt(origin.blockX + i, origin.blockY, origin.blockZ + 2)
                .location
                .add(0.5, 0.0, 0.5)
            val entity = world.spawnEntity(location, EntityType.ARMOR_STAND)
            entity.persistentDataContainer.set(key, PersistentDataType.STRING, "activity-$generation")
            entities += entity.uniqueId
        }

        return "chunksLoaded=${world.loadedChunks.size} requestedChunks=${chunks.size} " +
            "spawned=${entities.size} tagged=${tagged(world).size}"
    }

    fun status(): String {
        val world = world()
        return "chunksLoaded=${world.loadedChunks.size} tagged=${tagged(world).size} " +
            "trackedEntities=${entities.size} trackedChunks=${chunks.size}"
    }

    fun cleanup(): Int {
        val world = world ?: return 0
        val removed = tagged(world).onEach { it.remove() }.size
        entities.clear()
        chunks.forEach { (chunkX, chunkZ) -> world.setChunkForceLoaded(chunkX, chunkZ, false) }
        chunks.clear()
        return removed
    }

    private fun tagged(world: World) = world.entities.filter {
        it.persistentDataContainer.has(key, PersistentDataType.STRING)
    }

    override fun close() {
        cleanup()
    }
}
