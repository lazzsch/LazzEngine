package net.lazz.modules.sharkspawners.listener

import net.lazz.modules.sharkspawners.service.SharkSpawnersService
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.world.ChunkLoadEvent

class SpawnerChunkListener(
    private val service: SharkSpawnersService
) : Listener {

    @EventHandler
    fun onChunkLoad(event: ChunkLoadEvent) {
        if (!event.isNewChunk) return
        service.queueChunkForScan(event.chunk)
    }
}
