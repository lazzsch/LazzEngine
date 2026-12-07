package net.lazz.integration.probe

import net.lazz.core.Core
import net.lazz.core.services.module.AbstractModule
import net.lazz.core.services.module.runtime.ModuleStateSnapshot
import net.lazz.core.services.module.runtime.StatefulModule
import net.lazz.core.services.module.service.annotation.ModuleDepend
import java.io.File

@ModuleDepend("lazzpvp")
class ProbeModule(
    plugin: Core
) : AbstractModule(plugin = plugin, id = "lazzprobe"), StatefulModule {

    override val statePolicy: net.lazz.api.module.state.ModuleStatePolicy
        get() = if (java.io.File(context.plugin.dataFolder, "probe-strict").exists()) {
            net.lazz.api.module.state.ModuleStatePolicy.STRICT
        } else {
            net.lazz.api.module.state.ModuleStatePolicy.BEST_EFFORT
        }

    private var generationCounter: Int = 0
    private lateinit var activity: ActivitySession

    override fun onEnable() {
        generationCounter++
        activity = ActivitySession(plugin)
        context.trackResource("activity-session") { activity.close() }
        val api = context.requireService(net.lazz.examples.pvp.api.PvpApi::class)
        registerCommands(ProbeCommand(api, activity) { generationCounter })
        context.logger.info("PROBE enabled implementation=${api.implementationVersion()} counter=$generationCounter")
    }

    override fun onDisable() {
        if (!File(plugin.dataFolder, "probe-reentrant").exists()) return

        // Real-Paper regression fixture: a lifecycle request made synchronously
        // from a module callback must be rejected while the outer transaction owns
        // the lifecycle operation slot.
        plugin.server.dispatchCommand(plugin.server.consoleSender, "lazz modules reload lazzpvp")
        context.logger.info("PROBE_REENTRANT_CALLBACK_ATTEMPTED")
    }

    override fun exportState(): ModuleStateSnapshot {
        return ModuleStateSnapshot(1, mapOf("generationCounter" to generationCounter))
    }

    override fun restoreState(snapshot: ModuleStateSnapshot) {
        if (File(plugin.dataFolder, "probe-restore-fail").exists()) {
            throw IllegalStateException("INTENTIONAL state restore failure")
        }

        generationCounter = snapshot.get("generationCounter", Int::class.java) ?: generationCounter
        context.logger.info("PROBE state restored counter=$generationCounter")
    }
}
