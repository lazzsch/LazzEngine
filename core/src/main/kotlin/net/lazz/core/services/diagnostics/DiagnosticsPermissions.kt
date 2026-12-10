package net.lazz.core.services.diagnostics

import org.bukkit.permissions.Permissible

object DiagnosticsPermissions {
    const val ALL = "lazzengine.diagnostics.all"
    const val VIEW = "lazzengine.diagnostics.view"
    const val LOGS = "lazzengine.diagnostics.logs"
    const val DETAILS = "lazzengine.diagnostics.details"
    const val MANAGE = "lazzengine.diagnostics.manage"
    const val RESOLVE = "lazzengine.diagnostics.resolve"
    const val SUPPRESS = "lazzengine.diagnostics.suppress"
    const val EXPORT = "lazzengine.diagnostics.export"
    const val DISCORD = "lazzengine.diagnostics.discord"
    const val CONFIG = "lazzengine.diagnostics.config"
    const val NOTIFY = "lazzengine.diagnostics.notify"

    fun allows(permissible: Permissible, permission: String): Boolean =
        permissible.hasPermission(ALL) || permissible.hasPermission(permission)
}
