package net.lazz.modules.sharkspawners.menu

import net.lazz.core.Core
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

object MenuItemTags {

    private const val ACTION_KEY = "action"
    private const val VALUE_KEY = "value"

    fun tag(plugin: Core, item: ItemStack, action: String, value: String): ItemStack {
        val meta = item.itemMeta ?: return item
        val container = meta.persistentDataContainer

        container.set(NamespacedKey(plugin, ACTION_KEY), PersistentDataType.STRING, action)
        container.set(NamespacedKey(plugin, VALUE_KEY), PersistentDataType.STRING, value)

        item.itemMeta = meta
        return item
    }

    fun read(plugin: Core, item: ItemStack): Pair<String, String>? {
        val meta = item.itemMeta ?: return null
        val container = meta.persistentDataContainer

        val action = container.get(NamespacedKey(plugin, ACTION_KEY), PersistentDataType.STRING)
            ?: return null
        val value = container.get(NamespacedKey(plugin, VALUE_KEY), PersistentDataType.STRING)
            ?: return null

        return action to value
    }
}
