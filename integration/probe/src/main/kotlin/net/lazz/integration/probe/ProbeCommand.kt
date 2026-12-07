package net.lazz.integration.probe

import net.lazz.core.services.module.api.ModuleAPI
import net.lazz.core.services.module.service.command.ModuleCommandRegistry
import net.lazz.core.services.module.service.command.command
import net.lazz.core.services.module.service.command.enum.ModuleArgType
import net.lazz.core.services.module.service.command.`interface`.ModuleCommandExecutable
import net.lazz.examples.pvp.api.PvpApi
import java.util.UUID

class ProbeCommand(
    private val api: PvpApi,
    private val activity: ActivitySession,
    private val counter: () -> Int
) : ModuleCommandExecutable {

    override fun register(registry: ModuleCommandRegistry) {
        registry.command("lazzprobe") {
            permission = "lazzprobe.use"
            argument("action", ModuleArgType.STRING) {
                suggestions(
                    "identity", "status", "tag", "version", "counter", "hold",
                    "activity", "activity-status", "activity-cleanup"
                )
            }

            executesCtx { ctx ->
                val sender = ctx.sender
                val playerId = UUID.fromString("00000000-0000-0000-0000-000000000001")

                when (ctx.getString("action")?.lowercase() ?: "identity") {
                    "version" -> sender.sendMessage(
                        "PROBE version=${api.implementationVersion()} counter=${counter()}"
                    )

                    "counter" -> sender.sendMessage("PROBE counter=${counter()}")

                    "hold" -> {
                        Thread({
                            ModuleAPI.withLease(PvpApi.KEY, consumer = "lazzprobe") {
                                Thread.sleep(20_000)
                            }
                        }, "lazz-probe-lease").apply {
                            isDaemon = true
                            start()
                        }
                        sender.sendMessage("PROBE lease held for 20s")
                    }

                    "tag" -> {
                        api.markCombat(playerId, 5_000)
                        sender.sendMessage(
                            "PROBE tagged=${api.isInCombat(playerId)} " +
                                "remaining=${api.combatRemainingMillis(playerId)} " +
                                "version=${api.implementationVersion()}"
                        )
                    }

                    "status" -> sender.sendMessage(
                        "PROBE inCombat=${api.isInCombat(playerId)} " +
                            "remaining=${api.combatRemainingMillis(playerId)} " +
                            "version=${api.implementationVersion()}"
                    )

                    "activity" -> sender.sendMessage(
                        "PROBE activity ${activity.start(counter())} counter=${counter()}"
                    )

                    "activity-status" -> sender.sendMessage(
                        "PROBE activity-status ${activity.status()} counter=${counter()}"
                    )

                    "activity-cleanup" -> sender.sendMessage(
                        "PROBE activity-cleanup removed=${activity.cleanup()} " +
                            "${activity.status()} counter=${counter()}"
                    )

                    else -> {
                        val apiClass = PvpApi::class.java
                        val identity = api.javaClass.interfaces.any { it === apiClass }
                        sender.sendMessage(
                            "PROBE api=${apiClass.name} " +
                                "apiLoader=${apiClass.classLoader?.javaClass?.name} " +
                                "impl=${api.javaClass.name} " +
                                "implLoader=${api.javaClass.classLoader?.javaClass?.name} " +
                                "sameIdentity=$identity " +
                                "version=${api.implementationVersion()} counter=${counter()}"
                        )
                    }
                }
            }
        }
    }
}
