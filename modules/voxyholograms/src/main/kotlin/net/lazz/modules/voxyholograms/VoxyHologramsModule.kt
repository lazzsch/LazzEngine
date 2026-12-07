package net.lazz.modules.voxyholograms

import net.lazz.core.Core
import net.lazz.core.services.module.AbstractModule
import net.lazz.core.services.module.api.ModuleAPI

class VoxyHologramsModule(
    plugin: Core
) : AbstractModule(
    plugin = plugin,
    id = "voxyholograms"
) {

    private lateinit var service: HologramManager

    override fun onEnable() {
        service = ModuleAPI.require(HologramManager.KEY)

        if (!plugin.hasPacketEvents()) {
            plugin.logger.warning("[VoxyHolograms] PacketEvents API not initialized in core. Module will stay disabled.")
            return
        }

        service.start()
    }

    override fun onDisable() {
        if (::service.isInitialized) {
            service.stop()
        }

        super.onDisable()
    }
}
