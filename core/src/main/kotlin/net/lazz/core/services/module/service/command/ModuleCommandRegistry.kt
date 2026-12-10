package net.lazz.core.services.module.service.command

import dev.jorel.commandapi.CommandAPI
import dev.jorel.commandapi.CommandAPICommand
import dev.jorel.commandapi.arguments.Argument
import dev.jorel.commandapi.arguments.ArgumentSuggestions
import dev.jorel.commandapi.arguments.BooleanArgument
import dev.jorel.commandapi.arguments.DoubleArgument
import dev.jorel.commandapi.arguments.EntitySelectorArgument
import dev.jorel.commandapi.arguments.IntegerArgument
import dev.jorel.commandapi.arguments.StringArgument
import dev.jorel.commandapi.executors.CommandArguments
import dev.jorel.commandapi.executors.CommandExecutor
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import net.lazz.core.Core
import net.lazz.core.CoreState
import net.lazz.core.services.log.ServiceLogger
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.ModulePermissions
import net.lazz.core.services.module.data.ModuleCommandInfo
import net.lazz.core.services.module.service.command.args.CommandArgument
import net.lazz.core.services.module.service.command.data.CommandConfig
import net.lazz.core.services.module.service.command.enum.CommandMessageMode
import net.lazz.core.services.module.service.command.enum.ModuleArgType
import net.lazz.core.services.user.User
import net.lazz.core.services.user.UserService
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import java.util.concurrent.ConcurrentHashMap

class ModuleCommandRegistry(
    private val plugin: Core,
    private val moduleId: String
) {

    private val logger = ServiceLogger(plugin.logService, "ModuleService")
    private val commandInfos = ConcurrentHashMap<String, ModuleCommandInfo>()
    private val commandDefinitions = ConcurrentHashMap<String, RegisteredCommand>()
    private val legacySerializer = LegacyComponentSerializer.legacySection()

    private val service = plugin.services.get<ModuleService>()
    private val userService = plugin.services.get<UserService>()
    private val cooldown = service.getCooldown()

    private data class ResolvedPermission(
        val permission: String,
        val commandLabel: String,
        val fromSubCommand: Boolean
    )

    private data class RegisteredCommand(
        var config: CommandConfig,
        var arguments: List<CommandArgument>,
        var executor: (CommandContext) -> Unit,
        val literalSubCommands: Boolean
    )

    fun register(
        config: CommandConfig,
        arguments: List<CommandArgument>,
        executor: (CommandContext) -> Unit
    ) {
        val commandKey = config.name.lowercase()
        val firstStringArgumentIndex = arguments.indexOfFirst { it.type == ModuleArgType.STRING }
        val firstStringArgument = arguments.getOrNull(firstStringArgumentIndex)
        val literalSubCommands = shouldRegisterLiteralSubCommands(config, firstStringArgument)

        commandInfos[commandKey] = createCommandInfo(config)

        val existing = commandDefinitions[commandKey]
        if (existing != null) {
            existing.config = config
            existing.arguments = arguments
            existing.executor = executor

            if (existing.literalSubCommands != literalSubCommands) {
                logger.warn("[Module:$moduleId] Command '${config.name}' changed registration mode while loaded. The new structure will apply on unload/load.")
            }
            return
        }

        commandDefinitions[commandKey] = RegisteredCommand(
            config = config,
            arguments = arguments,
            executor = executor,
            literalSubCommands = literalSubCommands
        )

        if (literalSubCommands) {
            registerLiteralSubCommands(commandKey)
        } else {
            registerStandardCommand(commandKey)
        }
    }

    fun unregisterAll() {
        if (plugin.state == CoreState.STOPPING) {
            commandInfos.clear()
            commandDefinitions.clear()
            return
        }

        commandInfos.values.forEach { cmd ->
            try {
                CommandAPI.unregister(cmd.name, true)
                cmd.aliases.forEach { alias ->
                    CommandAPI.unregister(alias)
                    cooldown.clearCommand(alias)
                }
                cooldown.clearCommand(cmd.name)
            } catch (_: Exception) {
            }
        }

        commandInfos.clear()
        commandDefinitions.clear()
    }

    /**
     * Removes command metadata without touching CommandAPI. The manager batches all
     * unregisters of a reload into one main-thread task so CommandAPI performs a single
     * datapack reload instead of one per module.
     */
    fun drainForReload(): List<Pair<String, List<String>>> {
        if (plugin.state == CoreState.STOPPING) return emptyList()

        val drained = commandInfos.values.map { it.name to it.aliases.toList() }
        commandInfos.clear()
        commandDefinitions.clear()

        drained.forEach { (name, aliases) ->
            cooldown.clearCommand(name)
            aliases.forEach(cooldown::clearCommand)
        }

        return drained
    }

    fun getCommands(): List<ModuleCommandInfo> {
        return commandInfos.values.toList()
    }

    private fun registerStandardCommand(commandKey: String) {
        val definition = getCommandDefinition(commandKey)
        val config = definition.config
        val arguments = definition.arguments
        val firstStringArgumentIndex = arguments.indexOfFirst { it.type == ModuleArgType.STRING }

        val command = CommandAPICommand(config.name)
        applyAliases(command, config)
        command.withRequirement { sender ->
            getCommandDefinitionOrNull(commandKey)?.config?.let { definitionConfig ->
                canSeeRootCommand(sender, definitionConfig)
            } ?: false
        }

        val apiArgs = arguments.mapIndexed { index, arg ->
            createApiArgument(commandKey, arg, index, firstStringArgumentIndex)
        }

        if (apiArgs.isNotEmpty()) {
            command.withArguments(apiArgs)
        }

        command.executes(CommandExecutor { sender, args ->
            executeCommand(commandKey, sender, args)
        })

        command.register()
    }

    private fun registerLiteralSubCommands(commandKey: String) {
        val definition = getCommandDefinition(commandKey)
        val config = definition.config
        val arguments = definition.arguments
        val firstStringArgumentIndex = arguments.indexOfFirst { it.type == ModuleArgType.STRING }
        val subCommandArgument = arguments[firstStringArgumentIndex]
        val subCommands = subCommandArgument.suggestions.orEmpty()

        val command = CommandAPICommand(config.name)
        applyAliases(command, config)
        command.withRequirement { sender ->
            getCommandDefinitionOrNull(commandKey)?.config?.let { definitionConfig ->
                canSeeRootCommand(sender, definitionConfig)
            } ?: false
        }
        command.executes(CommandExecutor { sender, args ->
            executeCommand(commandKey, sender, args)
        })

        subCommands.forEach { subCommandName ->
            val subCommand = CommandAPICommand(subCommandName)
            val remainingArguments = arguments.filterIndexed { index, arg ->
                index != firstStringArgumentIndex && shouldIncludeArgumentForSubCommand(arg, subCommandName)
            }

            subCommand.withRequirement { sender ->
                getCommandDefinitionOrNull(commandKey)?.config?.let { definitionConfig ->
                    canSeeLiteralSubCommand(sender, definitionConfig, subCommandName)
                } ?: false
            }

            val apiArgs = remainingArguments.mapIndexed { index, arg ->
                createApiArgument(
                    commandKey = commandKey,
                    arg = arg,
                    index = index,
                    literalSubCommand = subCommandName
                )
            }

            if (apiArgs.isNotEmpty()) {
                subCommand.withArguments(apiArgs)
            }

            subCommand.executes(CommandExecutor { sender, args ->
                executeCommand(
                    commandKey = commandKey,
                    sender = sender,
                    args = args,
                    injectedArguments = mapOf(subCommandArgument.name to subCommandName),
                    rawPrefix = arrayOf(subCommandName)
                )
            })

            command.withSubcommand(subCommand)
        }

        command.register()
    }

    private fun createApiArgument(
        commandKey: String,
        arg: CommandArgument,
        index: Int,
        firstStringArgumentIndex: Int = -1,
        literalSubCommand: String? = null
    ): Argument<*> {
        val apiArg: Argument<*> = when (arg.type) {
            ModuleArgType.STRING -> StringArgument(arg.name)
            ModuleArgType.INTEGER -> IntegerArgument(arg.name)
            ModuleArgType.PLAYER -> EntitySelectorArgument.OnePlayer(arg.name)
            ModuleArgType.DOUBLE -> DoubleArgument(arg.name)
            ModuleArgType.BOOLEAN -> BooleanArgument(arg.name)
        }

        apiArg.setOptional(true)
        apiArg.replaceSuggestions(ArgumentSuggestions.stringCollection { infoSug ->
            resolveSuggestions(
                commandKey = commandKey,
                arg = arg,
                sender = infoSug.sender(),
                previousArgs = infoSug.previousArgs(),
                currentArgumentIndex = index,
                firstStringArgumentIndex = firstStringArgumentIndex,
                literalSubCommand = literalSubCommand
            )
        })

        return apiArg
    }

    private fun resolveSuggestions(
        commandKey: String,
        arg: CommandArgument,
        sender: CommandSender,
        previousArgs: CommandArguments,
        currentArgumentIndex: Int,
        firstStringArgumentIndex: Int,
        literalSubCommand: String? = null
    ): Collection<String> {
        val definition = getCommandDefinitionOrNull(commandKey) ?: return emptyList()
        val config = definition.config

        if (!isCommandAvailable()) {
            return emptyList()
        }

        val currentSubCommand = literalSubCommand
            ?: resolveSubCommandFromPreviousArgs(
                previousArgs = previousArgs,
                firstStringArgumentIndex = firstStringArgumentIndex,
                currentArgumentIndex = currentArgumentIndex
            )

        if (shouldHideSuggestionsForUnauthorizedSubCommand(config, sender, previousArgs, firstStringArgumentIndex, currentArgumentIndex)) {
            return emptyList()
        }

        if (currentSubCommand != null && !shouldIncludeArgumentForSubCommand(arg, currentSubCommand)) {
            return emptyList()
        }

        if (config.hideWithoutPermission && config.permission.isNotEmpty() && !hasPermission(sender, config.permission)) {
            return emptyList()
        }

        if (!arg.suggestions.isNullOrEmpty()) {
            val suggestions = arg.suggestions!!.toList()

            if (
                config.hideSubCommandsWithoutPermission &&
                arg.type == ModuleArgType.STRING &&
                currentArgumentIndex == firstStringArgumentIndex &&
                config.subCommandPermissions.isNotEmpty()
            ) {
                return suggestions.filter { suggestion ->
                    val subPermission = config.subCommandPermissions[suggestion.lowercase()]
                    subPermission == null || hasPermission(sender, subPermission)
                }
            }

            return suggestions
        }

        if (arg.type == ModuleArgType.PLAYER) {
            return Bukkit.getOnlinePlayers().map { it.name }
        }

        return emptyList()
    }

    private fun executeCommand(
        commandKey: String,
        sender: CommandSender,
        args: CommandArguments,
        injectedArguments: Map<String, Any> = emptyMap(),
        rawPrefix: Array<String> = emptyArray()
    ) {
        val definition = getCommandDefinitionOrNull(commandKey) ?: return
        val config = definition.config
        val arguments = definition.arguments
        val executor = definition.executor

        if (!isCommandAvailable()) {
            return
        }

        val player = sender as? Player
        val user = player?.let { userService.getLoaded(it.uniqueId) }
        val rawArgs = rawPrefix + args.args()
            .map { it?.toString() ?: "" }
            .toTypedArray()

        val resolvedPermission = resolvePermission(config, arguments, rawArgs)
        if (resolvedPermission != null && !hasPermission(sender, resolvedPermission.permission)) {
            handlePermissionDenied(config, sender, user, resolvedPermission)
            return
        }

        if (player != null && handleCooldown(config, sender, player, user)) {
            return
        }

        try {
            val map = injectedArguments.toMutableMap()

            arguments.forEach { arg ->
                if (map.containsKey(arg.name)) {
                    return@forEach
                }

                args.getOptional(arg.name).ifPresent { value ->
                    map[arg.name] = value
                }
            }

            val ctx = CommandContext(sender, map, rawArgs)
            executor(ctx)

        } catch (ex: Exception) {
            sendConfiguredMessage(config, sender, "§cInternal error.")
            logger.error("[Module:$moduleId] Error executing ${config.name}: ${ex.message}")
            ex.printStackTrace()
            plugin.captureDiagnostic(
                severity = net.lazz.api.diagnostics.DiagnosticSeverity.ERROR,
                message = "Managed command failed: ${config.name}",
                throwable = ex,
                moduleId = moduleId,
                operation = config.name,
                category = "command"
            )
        }
    }

    private fun handleCooldown(
        config: CommandConfig,
        sender: CommandSender,
        player: Player,
        user: User?
    ): Boolean {
        if (config.cooldown <= 0) {
            return false
        }

        val key = cooldown.buildKey(config.name, null)
        val bypass = config.cooldownBypassPermission.isNotEmpty() &&
            player.hasPermission(config.cooldownBypassPermission)

        if (bypass || player.isOp) {
            return false
        }

        val remaining = cooldown.getRemaining(
            key,
            player.uniqueId,
            config.cooldown
        )

        if (remaining <= 0) {
            cooldown.apply(key, player.uniqueId)
            return false
        }

        val seconds = String.format("%.1f", remaining / 1000.0)

        if (config.cooldownMessage.isNotEmpty()) {
            sendConfiguredMessage(
                config,
                sender,
                config.cooldownMessage
                    .replace("{seconds}", seconds)
                    .replace("{time}", seconds)
                    .replace("{command}", config.name)
            )
            return true
        }

        if (user != null) {
            if (config.cooldownMessageUser.isNotEmpty()) {
                sendConfiguredModuleMessage(
                    config,
                    user,
                    moduleId,
                    config.cooldownMessageUser,
                    "seconds" to seconds,
                    "time" to seconds,
                    "command" to config.name
                )
            } else {
                sendConfiguredCoreMessage(
                    config,
                    user,
                    "command.cooldown",
                    "seconds" to seconds,
                    "time" to seconds,
                    "command" to config.name
                )
            }
            return true
        }

        sendConfiguredMessage(config, sender, "§cPlease wait $seconds.")
        return true
    }

    private fun handlePermissionDenied(
        config: CommandConfig,
        sender: CommandSender,
        user: User?,
        resolvedPermission: ResolvedPermission
    ) {
        val perm = resolvedPermission.permission

        if (config.permissionMessage.isNotEmpty()) {
            sendConfiguredMessage(
                config,
                sender,
                config.permissionMessage
                    .replace("{permission}", perm)
                    .replace("{command}", resolvedPermission.commandLabel)
            )
            return
        }

        if (user != null) {
            if (config.permissionMessageUser.isNotEmpty()) {
                sendConfiguredModuleMessage(
                    config,
                    user,
                    moduleId,
                    config.permissionMessageUser,
                    "permission" to perm,
                    "command" to resolvedPermission.commandLabel
                )
            } else {
                sendConfiguredCoreMessage(
                    config,
                    user,
                    "command.no_permission",
                    "permission" to perm,
                    "command" to resolvedPermission.commandLabel
                )
            }
            return
        }

        sendConfiguredMessage(config, sender, "§cYou do not have permission §7$perm §cto use this command.")
    }

    private fun sendConfiguredMessage(
        config: CommandConfig,
        sender: CommandSender,
        message: String
    ) {
        if (config.messageMode == CommandMessageMode.ACTIONBAR && sender is Player) {
            sender.sendActionBar(legacySerializer.deserialize(message))
            return
        }

        sender.sendMessage(message)
    }

    private fun sendConfiguredModuleMessage(
        config: CommandConfig,
        user: User,
        moduleId: String,
        key: String,
        vararg placeholders: Pair<String, Any>
    ) {
        val player = Bukkit.getPlayer(user.uuid) ?: return
        val message = user.getMessage(moduleId, key, *placeholders)
        sendConfiguredMessage(config, player, message)
    }

    private fun sendConfiguredCoreMessage(
        config: CommandConfig,
        user: User,
        key: String,
        vararg placeholders: Pair<String, Any>
    ) {
        val player = Bukkit.getPlayer(user.uuid) ?: return
        val message = user.coreGetMsg(key, *placeholders)
        sendConfiguredMessage(config, player, message)
    }

    private fun applyAliases(command: CommandAPICommand, config: CommandConfig) {
        if (config.aliases.isNotEmpty()) {
            command.withAliases(*config.aliases.toTypedArray())
        }
    }

    private fun createCommandInfo(config: CommandConfig): ModuleCommandInfo {
        return ModuleCommandInfo(
            name = config.name,
            aliases = config.aliases,
            permission = config.permission.ifEmpty { null },
            subCommandPermissions = config.subCommandPermissions.toMap(),
            cooldown = config.cooldown,
            cooldownBypassPermission = config.cooldownBypassPermission.ifEmpty { null }
        )
    }

    private fun getCommandDefinition(commandKey: String): RegisteredCommand {
        return commandDefinitions[commandKey]
            ?: error("Command definition '$commandKey' is not registered for module '$moduleId'")
    }

    private fun getCommandDefinitionOrNull(commandKey: String): RegisteredCommand? {
        return commandDefinitions[commandKey]
    }

    private fun canSeeRootCommand(sender: CommandSender, config: CommandConfig): Boolean {
        if (!isCommandAvailable()) {
            return false
        }

        if (config.hideWithoutPermission && config.permission.isNotEmpty() && !hasPermission(sender, config.permission)) {
            return false
        }

        return true
    }

    private fun canSeeLiteralSubCommand(
        sender: CommandSender,
        config: CommandConfig,
        subCommandName: String
    ): Boolean {
        if (!canSeeRootCommand(sender, config)) {
            return false
        }

        val subPermission = config.subCommandPermissions[subCommandName.lowercase()]
        if (subPermission.isNullOrEmpty()) {
            return true
        }

        return hasPermission(sender, subPermission)
    }

    private fun isCommandAvailable(): Boolean {
        return service.isEnabled(moduleId) && !service.isLoading(moduleId)
    }

    private fun shouldRegisterLiteralSubCommands(
        config: CommandConfig,
        firstStringArgument: CommandArgument?
    ): Boolean {
        if (!config.hideSubCommandsWithoutPermission) {
            return false
        }

        if (firstStringArgument?.type != ModuleArgType.STRING) {
            return false
        }

        return !firstStringArgument.suggestions.isNullOrEmpty()
    }

    private fun shouldIncludeArgumentForSubCommand(
        argument: CommandArgument,
        subCommand: String
    ): Boolean {
        val allowedSubCommands = argument.allowedSubCommands ?: return true
        return subCommand.lowercase() in allowedSubCommands
    }

    private fun resolveSubCommandFromPreviousArgs(
        previousArgs: CommandArguments,
        firstStringArgumentIndex: Int,
        currentArgumentIndex: Int
    ): String? {
        if (firstStringArgumentIndex !in 0 until currentArgumentIndex) {
            return null
        }

        return previousArgs.getRaw(firstStringArgumentIndex)?.lowercase()
    }

    private fun resolvePermission(
        config: CommandConfig,
        arguments: List<CommandArgument>,
        rawArgs: Array<String>
    ): ResolvedPermission? {
        if (rawArgs.isNotEmpty() && config.subCommandPermissions.isNotEmpty()) {
            val firstStringArgumentIndex = arguments.indexOfFirst { it.type == ModuleArgType.STRING }

            if (firstStringArgumentIndex >= 0 && rawArgs.size > firstStringArgumentIndex) {
                val subCommand = rawArgs[firstStringArgumentIndex].lowercase()
                val subPermission = config.subCommandPermissions[subCommand]

                if (!subPermission.isNullOrEmpty()) {
                    return ResolvedPermission(
                        permission = subPermission,
                        commandLabel = "${config.name} $subCommand",
                        fromSubCommand = true
                    )
                }
            }
        }

        if (config.permission.isEmpty()) {
            return null
        }

        return ResolvedPermission(
            permission = config.permission,
            commandLabel = config.name,
            fromSubCommand = false
        )
    }

    private fun shouldHideSuggestionsForUnauthorizedSubCommand(
        config: CommandConfig,
        sender: CommandSender,
        previousArgs: CommandArguments,
        firstStringArgumentIndex: Int,
        currentArgumentIndex: Int
    ): Boolean {
        if (!config.hideSubCommandsWithoutPermission) {
            return false
        }

        if (config.subCommandPermissions.isEmpty()) {
            return false
        }

        if (firstStringArgumentIndex !in 0 until currentArgumentIndex) {
            return false
        }

        val subCommand = previousArgs.getRaw(firstStringArgumentIndex)?.lowercase() ?: return false
        val subPermission = config.subCommandPermissions[subCommand] ?: return false

        return !hasPermission(sender, subPermission)
    }

    private fun hasPermission(sender: CommandSender, permission: String): Boolean {
        return ModulePermissions.allows(sender, permission)
    }
}
