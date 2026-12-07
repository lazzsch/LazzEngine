package net.lazz.core.services.module.service.command.`interface`

import net.lazz.core.services.module.service.command.ModuleCommandRegistry

interface ModuleCommandExecutable {
    fun register(registry: ModuleCommandRegistry)
}