package net.lazz.core.services.module.service.command.args

import net.lazz.core.services.module.service.command.enum.ModuleArgType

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
