package net.lazz.modules.moneyexample

import net.lazz.core.services.file.FileService
import net.lazz.core.services.user.UserService
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent

class MoneyexampleListener(
    private val userService: UserService,
    fileService: FileService
) : Listener {

    private val config = fileService.getYaml("modules/moneyexample/config.yml")

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) {

        if (!config.get().getBoolean("join-message")) return

        val user = userService.getLoaded(event.player.uniqueId)
        if (user == null || !user.loaded) return

        user.msg("moneyexample", "join_message", "player" to event.player.name)
    }
}