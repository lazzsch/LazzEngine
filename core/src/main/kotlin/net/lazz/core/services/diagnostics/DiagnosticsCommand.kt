package net.lazz.core.services.diagnostics

import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.api.diagnostics.DiagnosticStatus
import net.lazz.core.services.language.CoreMessageResolver
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class DiagnosticsCommand(
    private val service: DiagnosticsService
) {

    private val messages = CoreMessageResolver(service.plugin)
    private val timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneOffset.UTC)

    fun execute(sender: CommandSender, args: Array<String>): Boolean {
        if (!DiagnosticsPermissions.allows(sender, DiagnosticsPermissions.VIEW)) {
            sender.sendMessage(message(sender, "diagnostics.no_permission", "permission" to DiagnosticsPermissions.VIEW))
            return true
        }

        return when (args.firstOrNull()?.lowercase()) {
            null, "", "status" -> {
                status(sender)
                true
            }
            "list" -> {
                list(sender, args.drop(1))
                true
            }
            "view" -> {
                view(sender, args.getOrNull(1))
                true
            }
            "acknowledge", "ack" -> {
                manage(sender, args, "acknowledged", DiagnosticsPermissions.MANAGE) {
                    service.acknowledge(it, sender.name, args.drop(2).joinToString(" ").ifBlank { null })
                }
            }
            "investigate" -> {
                manage(sender, args, "investigating", DiagnosticsPermissions.MANAGE) {
                    service.investigate(it, sender.name, args.drop(2).joinToString(" ").ifBlank { null })
                }
            }
            "resolve" -> {
                manage(sender, args, "resolved", DiagnosticsPermissions.RESOLVE) {
                    service.resolve(it, sender.name, args.drop(2).joinToString(" ").ifBlank { null })
                }
            }
            "suppress" -> {
                val id = args.getOrNull(1)
                if (id == null) {
                    sender.sendMessage(message(sender, "diagnostics.usage.suppress"))
                    return true
                }
                if (!DiagnosticsPermissions.allows(sender, DiagnosticsPermissions.SUPPRESS)) {
                    sender.sendMessage(message(sender, "diagnostics.no_permission", "permission" to DiagnosticsPermissions.SUPPRESS))
                    return true
                }
                val minutes = args.getOrNull(2)?.toLongOrNull()?.coerceIn(1, 43_200)
                val duration = minutes?.let { Duration.ofMinutes(it) }
                val note = args.drop(3).joinToString(" ").ifBlank { null }
                sendResult(sender, id, "suppressed", service.suppress(id, sender.name, note, duration))
                true
            }
            "reopen" -> {
                manage(sender, args, "reopened", DiagnosticsPermissions.MANAGE) {
                    service.reopen(it, sender.name, args.drop(2).joinToString(" ").ifBlank { null })
                }
            }
            "export" -> {
                export(sender, args.getOrNull(1))
                true
            }
            "discord" -> {
                discord(sender, args.drop(1))
                true
            }
            "reload" -> {
                if (!DiagnosticsPermissions.allows(sender, DiagnosticsPermissions.CONFIG)) {
                    sender.sendMessage(message(sender, "diagnostics.no_permission", "permission" to DiagnosticsPermissions.CONFIG))
                    return true
                }
                val loaded = service.reloadConfig()
                sender.sendMessage(message(sender, "diagnostics.reloaded", "enabled" to loaded.enabled, "discord" to loaded.discordEnabled))
                true
            }
            "menu" -> {
                if (sender !is Player) {
                    sender.sendMessage(message(sender, "module.command.player_only"))
                    return true
                }
                if (!DiagnosticsPermissions.allows(sender, DiagnosticsPermissions.VIEW)) {
                    sender.sendMessage(message(sender, "diagnostics.no_permission", "permission" to DiagnosticsPermissions.VIEW))
                    return true
                }
                DiagnosticsMenu(service).open(sender)
                true
            }
            else -> {
                sender.sendMessage(message(sender, "diagnostics.usage.summary"))
                true
            }
        }
    }

    private fun status(sender: CommandSender) {
        val stats = service.statistics()
        sender.sendMessage(message(sender, "diagnostics.status.header", "server" to service.serverInfo().name))
        sender.sendMessage(message(sender, "diagnostics.status.environment", "environment" to service.serverInfo().environment))
        sender.sendMessage(message(sender, "diagnostics.status.incidents", "open" to stats.openIncidents, "total" to stats.totalIncidents))
        sender.sendMessage(
            message(
                sender,
                "diagnostics.status.severities",
                "critical" to stats.criticalIncidents,
                "error" to stats.errorIncidents,
                "warning" to stats.warningIncidents
            )
        )
        sender.sendMessage(
            message(
                sender,
                "diagnostics.status.health",
                "modules" to stats.degradedModules,
                "services" to stats.unavailableServices
            )
        )
        sender.sendMessage(
            message(
                sender,
                "diagnostics.status.discord",
                "enabled" to service.isDiscordEnabled(),
                "pending" to stats.pendingNotifications,
                "dropped" to stats.droppedNotifications
            )
        )
    }

    private fun list(sender: CommandSender, args: List<String>) {
        val severity = args.firstOrNull()?.let { raw ->
            runCatching { DiagnosticSeverity.valueOf(raw.uppercase()) }.getOrNull()
        }
        val status = args.getOrNull(1)?.let { raw ->
            runCatching { DiagnosticStatus.valueOf(raw.uppercase()) }.getOrNull()
        }
        val incidents = service.query(
            severity = severity,
            status = status,
            limit = 20,
            sort = DiagnosticsService.Sort.SEVERITY
        )
        if (incidents.isEmpty()) {
            sender.sendMessage(message(sender, "diagnostics.list.empty"))
            return
        }
        sender.sendMessage(message(sender, "diagnostics.list.header", "count" to incidents.size))
        incidents.forEach { incident ->
            sender.sendMessage(
                message(
                    sender,
                    "diagnostics.list.line",
                    "id" to incident.shortId,
                    "severity" to incident.severity,
                    "status" to incident.status,
                    "module" to (incident.moduleId ?: incident.service ?: "core"),
                    "occurrences" to incident.occurrences,
                    "message" to incident.message.take(80)
                )
            )
        }
    }

    private fun view(sender: CommandSender, id: String?) {
        if (id == null) {
            sender.sendMessage(message(sender, "diagnostics.usage.view"))
            return
        }
        val incident = service.incident(id)
        if (incident == null) {
            sender.sendMessage(message(sender, "diagnostics.not_found", "id" to id))
            return
        }
        sender.sendMessage(message(sender, "diagnostics.view.header", "id" to incident.shortId))
        sender.sendMessage("${incident.severity} / ${incident.status} / occurrences=${incident.occurrences}")
        sender.sendMessage(message(sender, "diagnostics.view.source", "module" to (incident.moduleId ?: "n/a"), "service" to (incident.service ?: "n/a")))
        sender.sendMessage("${incident.exceptionType ?: "n/a"}: ${incident.message}")
        sender.sendMessage(
            message(
                sender,
                "diagnostics.view.location",
                "class" to (incident.className ?: "n/a"),
                "method" to (incident.methodName ?: "n/a"),
                "file" to (incident.fileName ?: "n/a"),
                "line" to (incident.lineNumber ?: "n/a")
            )
        )
        sender.sendMessage(
            message(
                sender,
                "diagnostics.view.times",
                "first" to time(incident.firstSeenAt),
                "last" to time(incident.lastSeenAt)
            )
        )
        sender.sendMessage(message(sender, "diagnostics.view.notification", "state" to incident.notificationState))
        if (DiagnosticsPermissions.allows(sender, DiagnosticsPermissions.DETAILS)) {
            incident.stackTrace?.lineSequence()?.take(20)?.forEach { sender.sendMessage("§8$it") }
            if (incident.causeChain.isNotEmpty()) {
                sender.sendMessage(message(sender, "diagnostics.view.causes"))
                incident.causeChain.forEach { sender.sendMessage("§7- $it") }
            }
        }
        if (incident.notes != null) {
            sender.sendMessage(message(sender, "diagnostics.view.notes", "notes" to (incident.notes ?: "")))
        }
    }

    private fun manage(
        sender: CommandSender,
        args: Array<String>,
        action: String,
        permission: String,
        operation: (String) -> Boolean
    ): Boolean {
        val id = args.getOrNull(1)
        if (id == null) {
            sender.sendMessage(message(sender, "diagnostics.usage.$action"))
            return true
        }
        if (!DiagnosticsPermissions.allows(sender, permission)) {
            sender.sendMessage(message(sender, "diagnostics.no_permission", "permission" to permission))
            return true
        }
        sendResult(sender, id, action, operation(id))
        return true
    }

    private fun sendResult(sender: CommandSender, id: String, action: String, success: Boolean) {
        sender.sendMessage(
            message(
                sender,
                if (success) "diagnostics.action.success" else "diagnostics.action.failed",
                "id" to id,
                "action" to action
            )
        )
    }

    private fun export(sender: CommandSender, id: String?) {
        if (!DiagnosticsPermissions.allows(sender, DiagnosticsPermissions.EXPORT)) {
            sender.sendMessage(message(sender, "diagnostics.no_permission", "permission" to DiagnosticsPermissions.EXPORT))
            return
        }
        if (id == null) {
            sender.sendMessage(message(sender, "diagnostics.usage.export"))
            return
        }
        val report = service.exportReport(id)
        if (report == null) {
            sender.sendMessage(message(sender, "diagnostics.not_found", "id" to id))
            return
        }
        val directory = File(service.plugin.dataFolder, "diagnostics/exports").apply { mkdirs() }
        val file = File(directory, "incident-${id.replace(Regex("[^A-Za-z0-9_.-]"), "_")}.txt")
        file.writeText(report, Charsets.UTF_8)
        sender.sendMessage(message(sender, "diagnostics.export.success", "file" to file.absolutePath))
    }

    private fun discord(sender: CommandSender, args: List<String>) {
        if (!DiagnosticsPermissions.allows(sender, DiagnosticsPermissions.DISCORD)) {
            sender.sendMessage(message(sender, "diagnostics.no_permission", "permission" to DiagnosticsPermissions.DISCORD))
            return
        }
        when (args.firstOrNull()?.lowercase()) {
            null, "status", "config" -> {
                val status = service.discordStatus()
                sender.sendMessage(message(sender, "diagnostics.discord.header", "enabled" to service.isDiscordEnabled()))
                if (status.isEmpty()) {
                    sender.sendMessage(message(sender, "diagnostics.discord.none"))
                } else {
                    status.forEach { (destination, state) ->
                        sender.sendMessage("§7- §f$destination§7: §e$state")
                    }
                }
                sender.sendMessage(
                    message(
                        sender,
                        "diagnostics.discord.metrics",
                        "sent" to service.notificationsSent(),
                        "failed" to service.notificationsFailed(),
                        "pending" to service.notificationsPending(),
                        "dropped" to service.notificationsDropped()
                    )
                )
                service.lastDiscordError()?.let {
                    sender.sendMessage(message(sender, "diagnostics.discord.last_error", "error" to it))
                }
            }
            "test" -> {
                val destination = args.getOrNull(1)
                val queued = service.sendDiscordTest(destination)
                sender.sendMessage(
                    message(
                        sender,
                        if (queued) "diagnostics.discord.test_queued" else "diagnostics.discord.test_failed",
                        "destination" to (destination ?: "default")
                    )
                )
            }
            else -> sender.sendMessage(message(sender, "diagnostics.usage.discord"))
        }
    }

    private fun message(sender: CommandSender, key: String, vararg placeholders: Pair<String, Any>): String {
        return messages.get(sender, key, *placeholders)
    }

    private fun time(epoch: Long): String = timeFormat.format(Instant.ofEpochMilli(epoch))
}
