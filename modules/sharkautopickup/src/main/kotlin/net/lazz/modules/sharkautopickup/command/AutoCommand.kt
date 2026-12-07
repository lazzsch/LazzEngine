package net.lazz.modules.sharkautopickup.command

import net.lazz.core.services.module.service.command.ModuleCommandRegistry
import net.lazz.core.services.module.service.command.command
import net.lazz.core.services.module.service.command.enum.CommandMessageMode
import net.lazz.core.services.module.service.command.`interface`.ModuleCommandExecutable
import net.lazz.core.services.user.UserService
import net.lazz.modules.sharkautopickup.menu.AutoMenu
import net.lazz.modules.sharkautopickup.service.AutoPickupService
import org.bukkit.entity.Player

class AutoCommand(
    private val userService: UserService,
    private val service: AutoPickupService
) : ModuleCommandExecutable {

    override fun register(registry: ModuleCommandRegistry) {
        registry.command("auto") {
            permission = "sharkautopickup.use"
            permissionMessageUser = "command.no_permission"
            messageMode = CommandMessageMode.ACTIONBAR
            cooldown = 3000
            cooldownBypassPermission = "sharkautopickup.bypasscooldown"
            cooldownMessageUser = "command.cooldown"

            executesCtx { ctx ->
                val sender = ctx.sender as? Player ?: return@executesCtx
                val user = userService.getLoaded(sender.uniqueId) ?: return@executesCtx
                if (!user.loaded) return@executesCtx

                AutoMenu.open(sender, service)
            }
        }
    }
}
