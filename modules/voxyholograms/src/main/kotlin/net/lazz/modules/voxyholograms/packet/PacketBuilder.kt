package net.lazz.modules.voxyholograms.packet

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.wrapper.PacketWrapper
import org.bukkit.entity.Player

internal fun PacketWrapper<*>.send(player: Player) {
    PacketEvents.getAPI().playerManager.sendPacket(player, this);
}
