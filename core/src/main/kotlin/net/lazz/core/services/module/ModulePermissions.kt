package net.lazz.core.services.module

import org.bukkit.permissions.Permissible

object ModulePermissions {
    const val ALL = "module.all"
    const val LOAD = "module.load"
    const val UNLOAD = "module.unload"
    const val SERVICES = "module.services"
    const val ENABLE = "module.enable"
    const val DISABLE = "module.disable"
    const val RELOAD = "module.reload"
    const val UPDATE = "module.update"
    const val ROLLBACK = "module.rollback"
    const val INFO = "module.info"

    fun allows(permissible: Permissible, permission: String): Boolean {
        return permissible.hasPermission(ALL) || permissible.hasPermission(permission)
    }
}
