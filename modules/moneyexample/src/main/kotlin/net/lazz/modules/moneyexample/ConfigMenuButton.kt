package net.lazz.modules.moneyexample

import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.module.menu.`interface`.ModuleMenuButton
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack

class ConfigMenuButton : ModuleMenuButton {

    override fun slot(): Int = 12

    override fun item(player: Player, moduleId: String, manager: ModuleService): ItemStack {
        return ItemStack(Material.COMPARATOR).apply {
            val meta = itemMeta!!
            meta.setDisplayName("§bConfigurações")
            meta.lore = listOf(
                "§7Gerencie as configurações",
                "§7do módulo.",
                "",
                "§eClique para abrir"
            )
            itemMeta = meta
        }
    }

    override fun click(
        player: Player,
        moduleId: String,
        manager: ModuleService,
        click: ClickType
    ) {
        player.sendMessage("§aAbrindo configurações do módulo §f$moduleId")
    }
}