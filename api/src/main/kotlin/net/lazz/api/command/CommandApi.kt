package net.lazz.api.command

import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

enum class ModuleArgType {
    STRING,
    INTEGER,
    PLAYER,
    DOUBLE,
    BOOLEAN
}

enum class CommandMessageMode {
    CHAT,
    ACTIONBAR
}

data class CommandConfig(
    val name: String,
    val aliases: List<String> = emptyList(),
    val permission: String = "",
    val subCommandPermissions: Map<String, String> = emptyMap(),
    val permissionMessage: String = "",
    val permissionMessageUser: String = "",
    val hideWithoutPermission: Boolean = false,
    val hideSubCommandsWithoutPermission: Boolean = false,
    val messageMode: CommandMessageMode = CommandMessageMode.CHAT,
    val cooldown: Long = 0,
    val cooldownBypassPermission: String = "",
    val cooldownMessage: String = "",
    val cooldownMessageUser: String = ""
)

class CommandArgument(
    val name: String,
    val type: ModuleArgType
) {
    var suggestions: List<String>? = null
    var allowedSubCommands: Set<String>? = null

    fun suggestions(vararg values: String) {
        suggestions = values.toList()
    }

    fun subCommands(vararg values: String) {
        allowedSubCommands = values.map { it.lowercase() }.toSet()
    }
}

interface CommandContext {
    val sender: CommandSender
    val rawArgs: Array<String>

    fun getString(name: String): String?
    fun getInt(name: String): Int?
    fun getDouble(name: String): Double?
    fun getBoolean(name: String): Boolean?
    fun getPlayer(name: String): Player?
}

data class CommandDefinition(
    val config: CommandConfig,
    val arguments: List<CommandArgument>,
    val executor: (CommandContext) -> Unit
)

interface CommandRegistry {
    fun command(name: String, block: CommandBuilder.() -> Unit)
}

fun interface ModuleCommand {
    fun register(registry: CommandRegistry)
}

class CommandBuilder(
    private val name: String
) {
    var aliases: List<String> = emptyList()
    var permission: String = ""
    var subCommandPermissions: Map<String, String> = emptyMap()
    var permissionMessage: String = ""
    var permissionMessageUser: String = ""
    var hideWithoutPermission: Boolean = false
    var hideSubCommandsWithoutPermission: Boolean = false
    var messageMode: CommandMessageMode = CommandMessageMode.CHAT
    var cooldown: Long = 0
    var cooldownBypassPermission: String = ""
    var cooldownMessage: String = ""
    var cooldownMessageUser: String = ""

    private val arguments = mutableListOf<CommandArgument>()
    private var executorContext: ((CommandContext) -> Unit)? = null
    private var executorLegacy: ((CommandSender, Array<String>) -> Unit)? = null

    fun argument(name: String, type: ModuleArgType, block: (CommandArgument.() -> Unit)? = null) {
        val argument = CommandArgument(name, type)
        block?.invoke(argument)
        arguments.add(argument)
    }

    fun executes(block: (CommandSender, Array<String>) -> Unit) {
        executorLegacy = block
    }

    fun executesCtx(block: (CommandContext) -> Unit) {
        executorContext = block
    }

    fun subCommandPermission(subCommand: String, permission: String) {
        subCommandPermissions = subCommandPermissions + (subCommand.lowercase() to permission)
    }

    fun subCommandPermissions(vararg entries: Pair<String, String>) {
        subCommandPermissions = subCommandPermissions + entries.associate {
            (subCommand, permission) -> subCommand.lowercase() to permission
        }
    }

    fun build(): CommandDefinition {
        val executor = executorContext ?: executorLegacy?.let { legacy ->
            { context: CommandContext -> legacy(context.sender, context.rawArgs) }
        } ?: error("Command '$name' has no executor")

        return CommandDefinition(
            config = CommandConfig(
                name = name,
                aliases = aliases,
                permission = permission,
                subCommandPermissions = subCommandPermissions,
                permissionMessage = permissionMessage,
                permissionMessageUser = permissionMessageUser,
                hideWithoutPermission = hideWithoutPermission,
                hideSubCommandsWithoutPermission = hideSubCommandsWithoutPermission,
                messageMode = messageMode,
                cooldown = cooldown,
                cooldownBypassPermission = cooldownBypassPermission,
                cooldownMessage = cooldownMessage,
                cooldownMessageUser = cooldownMessageUser
            ),
            arguments = arguments.toList(),
            executor = executor
        )
    }
}
