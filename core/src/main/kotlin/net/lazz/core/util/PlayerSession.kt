package net.lazz.core.util

import net.lazz.core.Core
import net.lazz.core.services.log.ServiceLogger
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener

abstract class PlayerSession(
    protected val plugin: Core,
    protected val player: Player
) : Listener {

    val logger = ServiceLogger(plugin.logService, "PlayerSession")

    protected var active = false
        private set

    fun start() {
        if (active) return

        active = true

        Bukkit.getPluginManager().registerEvents(this, plugin)

        try {
            onStart()
        } catch (ex: Exception) {
            logger.severe("[Session] Erro ao iniciar ${this::class.simpleName} (${player.name})")
            ex.printStackTrace()
            finish()
        }
    }

    protected open fun onStart() {}

    protected open fun onFinish() {}

    fun finish() {
        if (!active) return

        active = false

        HandlerList.unregisterAll(this)

        try {
            onFinish()
        } catch (ex: Exception) {
            logger.severe("[Session] Erro ao finalizar ${this::class.simpleName} (${player.name})")
            ex.printStackTrace()
        }
    }

    fun isActive(): Boolean = active
}