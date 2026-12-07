package net.lazz.core.services.smartiventory

import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object SmartInventorySyncRegistry {

    private data class Session(
        val owner: Any,
        val channels: Set<String>,
        val isActive: () -> Boolean,
        val refresh: () -> Unit
    )

    private val sessions = ConcurrentHashMap<UUID, Session>()

    fun track(
        player: Player,
        owner: Any,
        channels: Set<String>,
        isActive: () -> Boolean,
        refresh: () -> Unit
    ) {
        val normalizedChannels = normalizeChannels(channels)

        if (normalizedChannels.isEmpty()) {
            clear(player.uniqueId, owner)
            return
        }

        sessions[player.uniqueId] = Session(
            owner = owner,
            channels = normalizedChannels,
            isActive = isActive,
            refresh = refresh
        )
    }

    fun clear(playerId: UUID, owner: Any? = null) {
        if (owner == null) {
            sessions.remove(playerId)
            return
        }

        sessions.computeIfPresent(playerId) { _, session ->
            if (session.owner === owner) {
                null
            } else {
                session
            }
        }
    }

    /** Drops sessions subscribed to a channel prefix (used when a module unloads). */
    fun clearChannels(prefix: String) {
        val normalized = prefix.trim().lowercase()
        if (normalized.isEmpty()) return

        sessions.entries.removeIf { (_, session) ->
            session.channels.any { it.startsWith(normalized) }
        }
    }

    fun refresh(plugin: JavaPlugin, vararg channels: String) {
        val normalizedChannels = normalizeChannels(channels.asIterable())

        if (normalizedChannels.isEmpty() || !plugin.isEnabled) {
            return
        }

        if (Bukkit.isPrimaryThread()) {
            refreshMatching(normalizedChannels)
            return
        }

        plugin.server.scheduler.runTask(plugin, Runnable {
            refreshMatching(normalizedChannels)
        })
    }

    private fun refreshMatching(channels: Set<String>) {
        sessions.entries.removeIf { (_, session) ->
            if (!session.isActive()) {
                return@removeIf true
            }

            if (session.channels.none(channels::contains)) {
                return@removeIf false
            }

            session.refresh()
            !session.isActive()
        }
    }

    private fun normalizeChannels(channels: Iterable<String>): Set<String> {
        return channels.mapNotNull { channel ->
            channel.trim()
                .takeIf { it.isNotEmpty() }
                ?.lowercase()
        }.toSet()
    }
}
