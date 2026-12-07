package net.lazz.examples.chat

import net.lazz.core.Core
import net.lazz.core.services.module.AbstractModule
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.AsyncPlayerChatEvent

/**
 * Independent module used to prove that a LazzPvP reload does not touch unrelated
 * modules. It has no dependency on LazzPvP and no exported API.
 */
class LazzChatModule(
    plugin: Core
) : AbstractModule(plugin = plugin, id = "lazzchat") {

    override fun onEnable() {
        registerListeners(ChatListener())
    }

    private class ChatListener : Listener {
        @EventHandler
        fun onChat(event: AsyncPlayerChatEvent) {
            event.format = "<${event.player.name}> ${event.message}"
        }
    }
}
