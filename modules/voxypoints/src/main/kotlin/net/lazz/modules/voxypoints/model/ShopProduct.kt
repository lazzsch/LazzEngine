package net.lazz.modules.voxypoints.model

import org.bukkit.inventory.ItemStack

data class ShopProduct(
    val id: String,
    val slot: Int,
    val name: String,
    val price: Int,
    val displayItem: ItemStack,
    val lore: List<String>,
    val giveItems: List<ItemStack>,
    val commands: List<String>
) {

    @Suppress("DEPRECATION")
    fun toMenuItem(
        priceText: String,
        itemCount: Int
    ): ItemStack {
        val item = displayItem.clone()
        val meta = item.itemMeta ?: return item

        meta.setDisplayName(name)
        meta.lore = lore.map { line ->
            line
                .replace("{id}", id)
                .replace("{name}", name)
                .replace("{price}", priceText)
                .replace("{items}", itemCount.toString())
        }

        item.itemMeta = meta
        return item
    }
}
