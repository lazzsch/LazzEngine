package net.lazz.core.services.module.command

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.diagnostics.DiagnosticsCommand
import net.lazz.core.services.diagnostics.DiagnosticsService
import net.lazz.core.services.module.ModulePermissions
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.data.ModuleActionResult
import net.lazz.core.services.module.menu.ModuleMenu
import net.lazz.core.services.module.runtime.ReloadStrategy
import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.util.concurrent.CompletableFuture

class ModuleCommand(
    private val moduleService: ModuleService
) : CommandExecutor {

    private val menu by lazy { ModuleMenu(moduleService.plugin) }
    private val messages = CoreMessageResolver(moduleService.plugin)

    companion object {
        const val PERMISSION = "lazzengine.modules"
    }

    override fun onCommand(
        sender: CommandSender,
        command: Command,
        label: String,
        args: Array<String>
    ): Boolean {
        val effectiveArgs = if (args.firstOrNull()?.equals("modules", ignoreCase = true) == true) {
            args.drop(1).toTypedArray()
        } else {
            args
        }

        if (effectiveArgs.firstOrNull()?.lowercase() in setOf("diagnostics", "diag")) {
            val service = moduleService.plugin.diagnosticsOrNull()
            if (service == null) {
                sender.sendMessage(messages.get(sender, "diagnostics.unavailable"))
            } else {
                DiagnosticsCommand(service).execute(sender, effectiveArgs.drop(1).toTypedArray())
            }
            return true
        }

        if (!hasPermission(sender)) {
            return true
        }

        if (effectiveArgs.isEmpty()) {
            if (sender !is Player) {
                sender.sendMessage(messages.get(sender, "module.command.player_only"))
                return true
            }

            menu.open(sender)
            return true
        }

        when (effectiveArgs[0].lowercase()) {
            "enable" -> handleAction(
                sender = sender,
                module = effectiveArgs.getOrNull(1),
                usageKey = "module.command.usage.enable",
                progressKey = "module.command.progress.enable",
                errorKey = "module.command.error.enable",
                requiredPermission = ModulePermissions.ENABLE,
                action = { moduleService.enableCheckedAsync(it) }
            )

            "disable" -> handleAction(
                sender = sender,
                module = effectiveArgs.getOrNull(1),
                usageKey = "module.command.usage.disable",
                progressKey = "module.command.progress.disable",
                errorKey = "module.command.error.disable",
                requiredPermission = ModulePermissions.DISABLE,
                action = { moduleService.disableCheckedAsync(it) }
            )

            "reload" -> {
                val moduleId = effectiveArgs.getOrNull(1)
                val strategy = parseStrategy(effectiveArgs.getOrNull(2))

                handleAction(
                    sender = sender,
                    module = moduleId,
                    usageKey = "module.command.usage.reload",
                    progressKey = "module.command.progress.reload",
                    errorKey = "module.command.error.reload",
                    requiredPermission = ModulePermissions.RELOAD,
                    action = { moduleService.reloadCheckedAsync(it, strategy) }
                )
            }

            "load" -> handleAction(
                sender = sender,
                module = effectiveArgs.getOrNull(1),
                usageKey = "module.command.usage.load",
                progressKey = "module.command.progress.load",
                errorKey = "module.command.error.load",
                requiredPermission = ModulePermissions.LOAD,
                action = { moduleService.loadModuleAsync(it) }
            )

            "unload" -> handleAction(
                sender = sender,
                module = effectiveArgs.getOrNull(1),
                usageKey = "module.command.usage.unload",
                progressKey = "module.command.progress.unload",
                errorKey = "module.command.error.unload",
                requiredPermission = ModulePermissions.UNLOAD,
                action = { moduleService.unloadModuleAsync(it) }
            )

            "update" -> handleAction(
                sender = sender,
                module = effectiveArgs.getOrNull(1),
                usageKey = "module.command.usage.update",
                progressKey = "module.command.progress.update",
                errorKey = "module.command.error.update",
                requiredPermission = ModulePermissions.UPDATE,
                action = { moduleService.updateModuleAsync(it) }
            )

            "rollback" -> handleAction(
                sender = sender,
                module = effectiveArgs.getOrNull(1),
                usageKey = "module.command.usage.rollback",
                progressKey = "module.command.progress.rollback",
                errorKey = "module.command.error.rollback",
                requiredPermission = ModulePermissions.ROLLBACK,
                action = { moduleService.rollbackModuleAsync(it) }
            )

            "reload-plan" -> {
                val moduleId = effectiveArgs.getOrNull(1) ?: run {
                    sender.sendMessage(messages.get(sender, "module.command.usage.reload_plan"))
                    return true
                }

                if (!hasActionPermission(sender, ModulePermissions.RELOAD)) return true

                sendReport(sender, moduleService.reloadPlanReport(moduleId, parseStrategy(effectiveArgs.getOrNull(2))))
            }

            "dependencies" -> {
                val moduleId = effectiveArgs.getOrNull(1) ?: run {
                    sender.sendMessage(messages.get(sender, "module.command.usage.dependencies"))
                    return true
                }

                if (!hasActionPermission(sender, ModulePermissions.INFO)) return true

                sendReport(sender, moduleService.dependenciesReport(moduleId))
            }

            "diagnose" -> {
                val moduleId = effectiveArgs.getOrNull(1) ?: run {
                    sender.sendMessage(messages.get(sender, "module.command.usage.diagnose"))
                    return true
                }

                if (!hasActionPermission(sender, ModulePermissions.INFO)) return true

                sendReport(sender, moduleService.diagnose(moduleId))
            }

            "health" -> {
                if (!hasActionPermission(sender, ModulePermissions.INFO)) return true
                sendReport(sender, moduleService.healthReport())
            }

            "list" -> sendList(sender)
            "info" -> sendInfo(sender, effectiveArgs.getOrNull(1))

            else -> {
                sender.sendMessage(messages.get(sender, "module.command.invalid"))
                sender.sendMessage(messages.get(sender, "module.command.usage.summary"))
            }
        }

        return true
    }

    private fun parseStrategy(value: String?): ReloadStrategy {
        return when (value?.trim()?.uppercase()) {
            "ISOLATED" -> ReloadStrategy.ISOLATED
            else -> ReloadStrategy.SAFE
        }
    }

    private fun sendReport(sender: CommandSender, report: String) {
        report.lineSequence()
            .forEach { line ->
                if (line.isNotBlank()) sender.sendMessage(line)
            }
    }

    private fun hasPermission(sender: CommandSender): Boolean {
        if (ModulePermissions.allows(sender, PERMISSION)) {
            return true
        }

        sender.sendMessage(
            messages.get(
                sender,
                "command.no_permission",
                "permission" to PERMISSION,
                "command" to "lm"
            )
        )
        return false
    }

    private fun handleAction(
        sender: CommandSender,
        module: String?,
        usageKey: String,
        progressKey: String,
        errorKey: String,
        requiredPermission: String,
        action: (String) -> CompletableFuture<ModuleActionResult>
    ) {
        val moduleId = module ?: run {
            sender.sendMessage(messages.get(sender, usageKey))
            return
        }

        if (!hasActionPermission(sender, requiredPermission)) {
            return
        }

        sender.sendMessage(messages.get(sender, progressKey, "module" to moduleId))

        action(moduleId).whenComplete { result, ex ->
            moduleService.plugin.server.scheduler.runTask(moduleService.plugin, Runnable {
                if (ex != null) {
                    sender.sendMessage(
                        messages.get(
                            sender,
                            errorKey,
                            "module" to moduleId,
                            "reason" to (ex.message ?: "internal error")
                        )
                    )
                    ex.printStackTrace()
                    return@Runnable
                }

                if (result == null) {
                    sender.sendMessage(
                        messages.get(
                            sender,
                            errorKey,
                            "module" to moduleId,
                            "reason" to "empty result"
                        )
                    )
                    return@Runnable
                }

                sender.sendMessage(messages.resolve(sender, result))
            })
        }
    }

    private fun sendList(sender: CommandSender) {
        val modules = moduleService.getModules().sortedBy { it.id.lowercase() }

        sender.sendMessage(messages.get(sender, "module.command.list.header"))

        if (modules.isEmpty()) {
            sender.sendMessage(messages.get(sender, "module.command.list.empty"))
            return
        }

        modules.forEach { module ->
            sender.sendMessage(
                messages.get(
                    sender,
                    "module.command.list.entry",
                    "module" to module.id,
                    "version" to module.version,
                    "status" to statusText(sender, module.enabled)
                )
            )
        }
    }

    private fun sendInfo(sender: CommandSender, module: String?) {
        val moduleId = module ?: run {
            sender.sendMessage(messages.get(sender, "module.command.usage.info"))
            return
        }

        if (!hasActionPermission(sender, ModulePermissions.INFO)) {
            return
        }

        val desc = moduleService.getDescription(moduleId)

        if (desc == null) {
            sender.sendMessage(messages.get(sender, "module.command.info.not_found", "module" to moduleId))
            return
        }

        sender.sendMessage(messages.get(sender, "module.command.info.header"))
        sender.sendMessage(messages.get(sender, "module.command.info.name", "value" to desc.name))
        sender.sendMessage(messages.get(sender, "module.command.info.id", "value" to desc.id))
        sender.sendMessage(messages.get(sender, "module.command.info.version", "value" to desc.version))
        sender.sendMessage(
            messages.get(
                sender,
                "module.command.info.status",
                "value" to statusText(sender, moduleService.isEnabled(moduleId))
            )
        )
    }

    private fun statusText(sender: CommandSender, enabled: Boolean): String {
        return messages.get(
            sender,
            if (enabled) "module.shared.status.active" else "module.shared.status.disabled"
        )
    }

    private fun hasActionPermission(sender: CommandSender, permission: String): Boolean {
        if (ModulePermissions.allows(sender, permission)) {
            return true
        }

        sender.sendMessage(
            messages.get(
                sender,
                "module.shared.no_permission",
                "permission" to permission
            )
        )
        return false
    }
}
