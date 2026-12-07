package net.lazz.core.services.module.service.command

import org.bukkit.command.CommandSender
import org.bukkit.entity.Player

class CommandContext(
    val sender: CommandSender,
    private val args: Map<String, Any>,
    val rawArgs: Array<String>
) {

    fun getString(name: String): String? =
        args[name] as? String

    fun getInt(name: String): Int? =
        args[name] as? Int

    fun getDouble(name: String): Double? =
        args[name] as? Double

    fun getBoolean(name: String): Boolean? =
        args[name] as? Boolean

    fun getPlayer(name: String): Player? =
        args[name] as? Player
}