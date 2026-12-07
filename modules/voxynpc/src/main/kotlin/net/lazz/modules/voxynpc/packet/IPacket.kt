package net.lazz.modules.voxynpc.packet

import org.bukkit.entity.Player

interface IPacket {

    fun start()

    fun stop()

    fun playerChannel(player: Player): Any?
}
