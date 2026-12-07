package net.lazz.modules.sharkspawners.session

import net.lazz.core.Core
import net.lazz.core.util.PlayerSession
import net.lazz.modules.sharkspawners.service.SharkSpawnersService
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.player.AsyncPlayerChatEvent
import org.bukkit.event.player.PlayerQuitEvent

class SharkSpawnersInputSession(
    plugin: Core,
    player: Player,
    private val service: SharkSpawnersService
) : PlayerSession(plugin, player) {

    @EventHandler
    fun onChat(event: AsyncPlayerChatEvent) {
        if (event.player.uniqueId != player.uniqueId) return

        if (service.acceptInput(player.uniqueId, event.message)) {
            event.isCancelled = true
        }
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        if (event.player.uniqueId != player.uniqueId) return

        service.cancelInput(player.uniqueId, notify = false, finishSession = false)
        finish()
    }
}
