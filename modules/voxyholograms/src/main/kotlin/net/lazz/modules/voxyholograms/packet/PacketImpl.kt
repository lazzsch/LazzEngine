package net.lazz.modules.voxyholograms.packet

import org.jetbrains.annotations.ApiStatus

enum class PacketImpl(val impl: IPacket) {

    @ApiStatus.Experimental
    PacketEvents(PacketEventsPackets())
}
