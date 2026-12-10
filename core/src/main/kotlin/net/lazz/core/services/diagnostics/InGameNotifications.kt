package net.lazz.core.services.diagnostics

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.lazz.api.diagnostics.DiagnosticEvent
import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.api.diagnostics.DiagnosticSnapshot
import org.bukkit.event.EventHandler
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Optional in-game administrative alerts. It only uses sanitized incident snapshots and
 * respects the notify permission, severity threshold, per-player cooldown and config.
 */
class InGameNotifications(
    private val service: DiagnosticsService,
    private val config: () -> InGameNotificationSettings
) : AutoCloseable {

    private val plugin = service.plugin
    private val lastAlertAt = ConcurrentHashMap<UUID, Long>()
    private val listeners = object : Listener {
        @EventHandler
        fun onJoin(event: PlayerJoinEvent) {
            val settings = config()
            if (!settings.enabled || !settings.notifyOnLogin || !settings.loginSummary) return
            plugin.server.scheduler.runTaskLater(plugin, Runnable {
                sendLoginSummary(event.player)
            }, 40L)
        }
    }

    private val subscription = service.subscribe { event ->
        if (event.type == DiagnosticEvent.Type.CREATED ||
            event.type == DiagnosticEvent.Type.SEVERITY_CHANGED
        ) {
            event.incident?.let { notifyPlayers(it) }
        }
    }

    init {
        plugin.server.pluginManager.registerEvents(listeners, plugin)
    }

    private fun notifyPlayers(incident: DiagnosticSnapshot) {
        val settings = config()
        if (!settings.enabled) return
        if (incident.severity.ordinal < settings.minimumSeverity.ordinal) return

        val now = System.currentTimeMillis()
        plugin.server.onlinePlayers.forEach { player ->
            if (!player.hasPermission(DiagnosticsPermissions.NOTIFY)) return@forEach
            val last = lastAlertAt[player.uniqueId] ?: 0
            val minimumGap = if (incident.severity == DiagnosticSeverity.CRITICAL) {
                minOf(settings.cooldownSeconds * 1_000, 5_000)
            } else {
                settings.cooldownSeconds * 1_000
            }
            if (now - last < minimumGap) return@forEach
            lastAlertAt[player.uniqueId] = now

            if (settings.chat) {
                player.sendMessage(chatComponent(incident))
            }
            if (settings.actionBar) {
                player.sendActionBar(actionBarComponent(incident))
            }
            if (settings.sound) {
                runCatching {
                    player.playSound(player.location, settings.soundName, 1.0f, 1.0f)
                }
            }
        }
    }

    private fun sendLoginSummary(player: org.bukkit.entity.Player) {
        val settings = config()
        if (!settings.enabled || !player.hasPermission(DiagnosticsPermissions.NOTIFY)) return

        val statistics = service.statistics()
        val server = service.serverInfo()
        player.sendMessage(
            Component.text("[LazzEngine] ", NamedTextColor.DARK_GRAY)
                .append(Component.text("Diagnostics", NamedTextColor.AQUA))
                .append(Component.text(" — ${server.name} (${server.environment})", NamedTextColor.GRAY))
        )
        player.sendMessage(
            Component.text(
                "Open: ${statistics.openIncidents} | Critical: ${statistics.criticalIncidents} " +
                    "| Errors: ${statistics.errorIncidents} | Warnings: ${statistics.warningIncidents}",
                NamedTextColor.GRAY
            )
        )
        val top = service.query(
            status = null,
            limit = settings.summaryLimit,
            sort = DiagnosticsService.Sort.SEVERITY
        ).filter { it.status != net.lazz.api.diagnostics.DiagnosticStatus.RESOLVED }
        top.forEach { incident ->
            player.sendMessage(chatComponent(incident, prefix = "• "))
        }
        player.sendMessage(
            Component.text("Click an incident to open details, or use ", NamedTextColor.DARK_GRAY)
                .append(
                    Component.text("/lazz diagnostics", NamedTextColor.AQUA)
                        .clickEvent(ClickEvent.runCommand("/lazz diagnostics menu"))
                )
        )
    }

    private fun chatComponent(incident: DiagnosticSnapshot, prefix: String = ""): Component {
        val color = color(incident.severity)
        val subject = subject(incident)
        val hover = Component.text()
            .append(Component.text("Server: ${incident.server.name} (${incident.server.environment})\n", NamedTextColor.GRAY))
            .append(Component.text("Network: ${incident.server.network ?: "n/a"} | Region: ${incident.server.region ?: "n/a"}\n", NamedTextColor.GRAY))
            .append(Component.text("Instance: ${incident.server.instanceId ?: "n/a"}\n", NamedTextColor.GRAY))
            .append(Component.text("Module: ${incident.moduleId ?: "n/a"} ${incident.moduleVersion ?: ""}\n", NamedTextColor.GRAY))
            .append(Component.text("Service: ${incident.service ?: "n/a"}\n", NamedTextColor.GRAY))
            .append(Component.text("Incident: ${incident.shortId}\n", NamedTextColor.GRAY))
            .append(Component.text("Occurrences: ${incident.occurrences}\n", NamedTextColor.GRAY))
            .append(Component.text("Click to open details.", NamedTextColor.AQUA))
            .build()

        return Component.text(prefix, NamedTextColor.DARK_GRAY)
            .append(Component.text("[LazzEngine] ", NamedTextColor.DARK_GRAY))
            .append(Component.text(incident.severity.name, color).decorate(TextDecoration.BOLD))
            .append(Component.text(" — ", NamedTextColor.GRAY))
            .append(Component.text(subject, NamedTextColor.WHITE))
            .append(Component.text(": ${incident.message.take(140)}", NamedTextColor.GRAY))
            .append(Component.text(" (${incident.shortId})", NamedTextColor.DARK_GRAY))
            .clickEvent(ClickEvent.runCommand("/lazz diagnostics view ${incident.shortId}"))
            .hoverEvent(HoverEvent.showText(hover))
    }

    private fun actionBarComponent(incident: DiagnosticSnapshot): Component {
        return Component.text("[LazzEngine] ", NamedTextColor.DARK_GRAY)
            .append(Component.text(incident.severity.name, color(incident.severity)))
            .append(Component.text(" ${subject(incident)}: ${incident.message.take(80)}", NamedTextColor.GRAY))
    }

    private fun subject(incident: DiagnosticSnapshot): String =
        incident.moduleId ?: incident.service ?: incident.sourceType.name

    private fun color(severity: DiagnosticSeverity): NamedTextColor = when (severity) {
        DiagnosticSeverity.CRITICAL -> NamedTextColor.RED
        DiagnosticSeverity.ERROR -> NamedTextColor.GOLD
        DiagnosticSeverity.WARNING -> NamedTextColor.YELLOW
        DiagnosticSeverity.INFO -> NamedTextColor.AQUA
        DiagnosticSeverity.DEBUG -> NamedTextColor.DARK_GRAY
    }

    override fun close() {
        runCatching { subscription.close() }
        runCatching { HandlerList.unregisterAll(listeners) }
        lastAlertAt.clear()
    }
}
