package net.lazz.core.services.module.menu.registry

import net.lazz.core.services.module.menu.`interface`.ModuleMenuButton
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

object ModuleMenuButtonRegistry {

    private val buttons = ConcurrentHashMap<String, MutableList<ModuleMenuButton>>()

    fun register(moduleId: String, button: ModuleMenuButton) {
        val key = moduleId.lowercase()

        val list = buttons.computeIfAbsent(key) { CopyOnWriteArrayList() }

        if (list.any { it === button || (it::class == button::class && it.slot() == button.slot()) }) return

        list.add(button)
    }

    fun unregister(moduleId: String, button: ModuleMenuButton) {
        val key = moduleId.lowercase()
        val list = buttons[key] ?: return

        list.removeAll { it === button }
        if (list.isEmpty()) buttons.remove(key, list)
    }

    fun get(moduleId: String): List<ModuleMenuButton> {
        return buttons[moduleId.lowercase()]?.toList() ?: emptyList()
    }

    fun unregisterAll(moduleId: String) {
        buttons.remove(moduleId.lowercase())
    }

    fun clear() {
        buttons.clear()
    }
}
