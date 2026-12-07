package net.lazz.core.services.module.service.command

import net.lazz.core.services.module.service.command.builder.CommandBuilder

fun ModuleCommandRegistry.command(
    name: String,
    block: CommandBuilder.() -> Unit
) {

    val builder = CommandBuilder(name)
    builder.apply(block)

    val (config, arguments, executor) = builder.build()

    register(config, arguments, executor)
}