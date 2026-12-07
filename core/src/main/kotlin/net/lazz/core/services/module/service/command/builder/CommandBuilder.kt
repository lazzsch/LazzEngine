package net.lazz.core.services.module.service.command.builder

import net.lazz.core.services.module.service.command.CommandContext
import net.lazz.core.services.module.service.command.args.CommandArgument
import net.lazz.core.services.module.service.command.data.CommandConfig
import net.lazz.core.services.module.service.command.enum.CommandMessageMode
import net.lazz.core.services.module.service.command.enum.ModuleArgType
import org.bukkit.command.CommandSender

class CommandBuilder(
    private val name: String
) {

    // Aliases secundarios do comando principal.
    var aliases: List<String> = emptyList()

    // Permissao base do comando.
    var permission: String = ""

    // Permissao especifica por subcomando.
    // Ex.: "add" -> "cash.money.add"
    var subCommandPermissions: Map<String, String> = emptyMap()

    // Mensagem direta enviada quando faltar permissao.
    var permissionMessage: String = ""

    // Chave de linguagem do modulo usada quando faltar permissao.
    var permissionMessageUser: String = ""

    // Se true, oculta o comando raiz de quem nao tem a permissao base.
    var hideWithoutPermission: Boolean = false

    // Se true, oculta subcomandos sem permissao no parser/autocomplete.
    var hideSubCommandsWithoutPermission: Boolean = false

    // Define se as mensagens automaticas do registry saem no chat ou na actionbar.
    var messageMode: CommandMessageMode = CommandMessageMode.CHAT

    // Cooldown em milissegundos.
    var cooldown: Long = 0

    // Permissao que ignora o cooldown.
    var cooldownBypassPermission: String = ""

    // Mensagem direta enviada quando o comando estiver em cooldown.
    var cooldownMessage: String = ""

    // Chave de linguagem do modulo usada quando o comando estiver em cooldown.
    var cooldownMessageUser: String = ""

    // Lista interna de argumentos declarados na DSL.
    private val arguments = mutableListOf<CommandArgument>()

    // Adiciona um argumento ao comando e permite configurar sugestoes/subcomandos no bloco.
    fun argument(
        name: String,
        type: ModuleArgType,
        block: (CommandArgument.() -> Unit)? = null
    ) {
        val arg = CommandArgument(name, type)
        block?.invoke(arg)
        arguments.add(arg)
    }

    // Executor legado que recebe sender + raw args.
    private var executorLegacy: ((CommandSender, Array<String>) -> Unit)? = null

    // Define o executor legado.
    fun executes(block: (CommandSender, Array<String>) -> Unit) {
        executorLegacy = block
    }

    // Executor moderno baseado em CommandContext.
    private var executorContext: ((CommandContext) -> Unit)? = null

    // Define o executor moderno.
    fun executesCtx(block: (CommandContext) -> Unit) {
        executorContext = block
    }

    // Registra a permissao de um unico subcomando.
    fun subCommandPermission(subCommand: String, permission: String) {
        subCommandPermissions = subCommandPermissions + (subCommand.lowercase() to permission)
    }

    // Registra varias permissoes de subcomando de uma vez.
    fun subCommandPermissions(vararg entries: Pair<String, String>) {
        subCommandPermissions = subCommandPermissions + entries.associate { (subCommand, permission) ->
            subCommand.lowercase() to permission
        }
    }

    // Converte a DSL em config + argumentos + executor final consumidos pelo registry.
    fun build(): Triple<
            CommandConfig,
            List<CommandArgument>,
                (CommandContext) -> Unit
            > {

        // Prioriza o executor com contexto. Se nao existir, adapta o legado para CommandContext.
        val finalExecutor = executorContext ?: executorLegacy?.let { legacy ->

            return@let { ctx: CommandContext ->
                val argsArray = ctx.rawArgs
                legacy(ctx.sender, argsArray)
            }

        } ?: error("Command '$name' has no executor")

        val config = CommandConfig(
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
        )

        return Triple(config, arguments, finalExecutor)
    }
}
