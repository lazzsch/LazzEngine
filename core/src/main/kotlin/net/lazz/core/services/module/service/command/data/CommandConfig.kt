package net.lazz.core.services.module.service.command.data

import net.lazz.core.services.module.service.command.enum.CommandMessageMode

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
