package net.lazz.modules.voxyholograms.hologram

import org.bukkit.entity.Player
import java.util.concurrent.ConcurrentHashMap

data class PrivateConfig(
    private val hologram: Hologram,
) {
    val seeingPlayers: MutableSet<Player> = ConcurrentHashMap.newKeySet() // faster writes

    fun load() {
        if (hologram.lines.isEmpty()) {
            throw RuntimeException("its not possible to create an empty hologram")
        }
        hologram.loader().load(hologram)
    }
}
