package net.lazz.core.services.module.menu.registry

import net.lazz.core.services.module.menu.`interface`.ModuleMenuButton
import java.util.concurrent.ConcurrentHashMap

object ModuleMenuButtonRegistry {

    private val buttons = ConcurrentHashMap<String, MutableList<ModuleMenuButton>>()

    fun register(moduleId: String, button: ModuleMenuButton) {
        val key = moduleId.lowercase()

        val list = buttons.computeIfAbsent(key) { mutableListOf() }

        if (list.any { it::class == button::class }) return

        list.add(button)
    }

    fun get(moduleId: String): List<ModuleMenuButton> {
        return buttons[moduleId.lowercase()] ?: emptyList()
    }

    fun unregisterAll(moduleId: String) {
        buttons.remove(moduleId.lowercase())
    }

    fun clear() {
        buttons.clear()
    }
}