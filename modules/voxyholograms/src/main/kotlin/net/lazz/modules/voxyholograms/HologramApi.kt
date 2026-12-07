package net.lazz.modules.voxyholograms

import net.lazz.core.services.module.api.ModuleAPI
import net.lazz.modules.voxyholograms.packet.IPacket

object HologramApi {

    fun manager(): HologramManager {
        return ModuleAPI.require(HologramManager.KEY)
    }

    fun plugin() = manager().plugin

    fun packetImpl(): IPacket = manager().packetImpl
}
