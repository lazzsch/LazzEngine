package net.lazz.integration.metrics

import net.lazz.core.Core
import net.lazz.core.services.module.AbstractModule

class MetricsModule(
    plugin: Core
) : AbstractModule(plugin = plugin, id = "lazzmetrics") {

    override fun onEnable() {
        registerCommands(MetricsCommand())
    }
}
