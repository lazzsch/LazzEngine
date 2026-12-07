package net.lazz.modules.voxynpc.packet

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.event.PacketListener
import com.github.retrooper.packetevents.event.PacketListenerCommon
import com.github.retrooper.packetevents.event.PacketListenerPriority
import com.github.retrooper.packetevents.event.PacketReceiveEvent
import com.github.retrooper.packetevents.protocol.packettype.PacketType
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity
import net.lazz.core.services.module.api.ModuleAPI
import org.bukkit.entity.Player

class PacketEventsPackets : IPacket, PacketListener {

    private var packetListenerHandle: PacketListenerCommon? = null

    override fun start() {
        if (packetListenerHandle != null) {
            return
        }

        val handle = asAbstract(PacketListenerPriority.NORMAL)
        PacketEvents.getAPI().eventManager.registerListener(handle)
        packetListenerHandle = handle
    }

    override fun stop() {
        val handle = packetListenerHandle ?: return

        runCatching {
            PacketEvents.getAPI().eventManager.unregisterListener(handle)
        }

        packetListenerHandle = null
    }

    override fun playerChannel(player: Player): Any? {
        return runCatching {
            PacketEvents.getAPI().playerManager.getChannel(player)
        }.getOrNull()
    }

    override fun onPacketReceive(event: PacketReceiveEvent) {
        if (event.packetType != PacketType.Play.Client.INTERACT_ENTITY) {
            return
        }

        val wrapper = WrapperPlayClientInteractEntity(event)
        if (ModuleAPI.callAs<Boolean>("voxynpc", "handleInteract", wrapper.entityId, event.user.uuid) != true) {
            return
        }

        event.isCancelled = true
    }
}
