package net.lazz.core.api

import net.lazz.api.command.CommandBuilder
import net.lazz.api.command.CommandContext
import net.lazz.api.command.CommandDefinition
import net.lazz.api.command.CommandRegistry
import net.lazz.core.services.module.service.command.ModuleCommandRegistry
import net.lazz.core.services.module.service.command.args.CommandArgument as CoreArgument
import net.lazz.core.services.module.service.command.data.CommandConfig as CoreConfig
import net.lazz.core.services.module.service.command.enum.CommandMessageMode as CoreMessageMode
import net.lazz.core.services.module.service.command.enum.ModuleArgType as CoreArgType

/**
 * Adapts the public command DSL to the Core's command implementation. The public module
 * never sees CommandAPI or the Core registry class.
 */
class ApiCommandRegistryAdapter(
    private val core: ModuleCommandRegistry
) : CommandRegistry {

    override fun command(name: String, block: CommandBuilder.() -> Unit) {
        val definition = CommandBuilder(name).apply(block).build()
        core.register(
            config = definition.toCoreConfig(),
            arguments = definition.arguments.map { it.toCoreArgument() },
            executor = { coreContext -> definition.executor(ApiCommandContext(coreContext)) }
        )
    }

    private fun CommandDefinition.toCoreConfig(): CoreConfig {
        return CoreConfig(
            name = config.name,
            aliases = config.aliases,
            permission = config.permission,
            subCommandPermissions = config.subCommandPermissions,
            permissionMessage = config.permissionMessage,
            permissionMessageUser = config.permissionMessageUser,
            hideWithoutPermission = config.hideWithoutPermission,
            hideSubCommandsWithoutPermission = config.hideSubCommandsWithoutPermission,
            messageMode = CoreMessageMode.valueOf(config.messageMode.name),
            cooldown = config.cooldown,
            cooldownBypassPermission = config.cooldownBypassPermission,
            cooldownMessage = config.cooldownMessage,
            cooldownMessageUser = config.cooldownMessageUser
        )
    }

    private fun net.lazz.api.command.CommandArgument.toCoreArgument(): CoreArgument {
        return CoreArgument(name, CoreArgType.valueOf(type.name)).also { argument ->
            suggestions?.let { argument.suggestions(*it.toTypedArray()) }
            allowedSubCommands?.let { argument.subCommands(*it.toTypedArray()) }
        }
    }
}

private class ApiCommandContext(
    private val core: net.lazz.core.services.module.service.command.CommandContext
) : CommandContext {
    override val sender get() = core.sender
    override val rawArgs get() = core.rawArgs

    override fun getString(name: String): String? = core.getString(name)
    override fun getInt(name: String): Int? = core.getInt(name)
    override fun getDouble(name: String): Double? = core.getDouble(name)
    override fun getBoolean(name: String): Boolean? = core.getBoolean(name)
    override fun getPlayer(name: String): org.bukkit.entity.Player? = core.getPlayer(name)
}
