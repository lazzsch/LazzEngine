package net.lazz.integration.metrics

import net.lazz.core.services.module.service.command.ModuleCommandRegistry
import net.lazz.core.services.module.service.command.command
import net.lazz.core.services.module.service.command.`interface`.ModuleCommandExecutable
import org.bukkit.Bukkit
import java.lang.management.ManagementFactory

class MetricsCommand : ModuleCommandExecutable {

    override fun register(registry: ModuleCommandRegistry) {
        registry.command("lazzmetrics") {
            executesCtx { ctx ->
                val tickTimes = Bukkit.getTickTimes()
                    .map { it / 1_000_000.0 }
                    .sorted()

                fun percentile(p: Double): Double {
                    if (tickTimes.isEmpty()) return 0.0
                    val index = ((tickTimes.size - 1) * p).toInt().coerceIn(0, tickTimes.lastIndex)
                    return tickTimes[index]
                }

                val tps = Bukkit.getTPS()
                val heap = ManagementFactory.getMemoryMXBean().heapMemoryUsage
                val metaspace = ManagementFactory.getMemoryPoolMXBeans()
                    .firstOrNull { it.name.contains("Metaspace", ignoreCase = true) }
                    ?.usage?.used ?: 0
                val classLoading = ManagementFactory.getClassLoadingMXBean()
                val reloads = net.lazz.core.services.module.api.ModuleAPI.manager
                    .getReloadHistory("lazzpvp")
                    .filter { it.outcome == net.lazz.core.services.module.runtime.ReloadOutcome.SUCCESS }
                val reloadAverage = if (reloads.isEmpty()) 0.0 else reloads.map { it.durationMs }.average()
                val reloadMax = reloads.maxOfOrNull { it.durationMs } ?: 0

                ctx.sender.sendMessage(
                    "METRICS tps=${tps.joinToString(",") { "%.1f".format(it) }} " +
                        "msptAvg=${"%.2f".format(tickTimes.average())} " +
                        "p95=${"%.2f".format(percentile(0.95))} " +
                        "p99=${"%.2f".format(percentile(0.99))} " +
                        "heapMb=${heap.used / 1024 / 1024} " +
                        "metaMb=${metaspace / 1024 / 1024} " +
                        "loadedClasses=${classLoading.loadedClassCount} " +
                        "threads=${Thread.getAllStackTraces().size} " +
                        "tick=${Bukkit.getCurrentTick()} " +
                        "reloads=${reloads.size} " +
                        "reloadAvgMs=${"%.1f".format(reloadAverage)} " +
                        "reloadMaxMs=$reloadMax"
                )
            }
        }
    }
}
