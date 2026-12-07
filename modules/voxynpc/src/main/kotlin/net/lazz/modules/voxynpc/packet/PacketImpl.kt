package net.lazz.modules.voxynpc.packet

import org.jetbrains.annotations.ApiStatus

enum class PacketImpl(val impl: IPacket) {

    @ApiStatus.Experimental
    PacketEvents(PacketEventsPackets())
}
