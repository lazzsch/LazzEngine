package net.lazz.modules.voxypoints.menu

import net.lazz.core.services.language.CoreMessageResolver
import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.modules.voxypoints.VoxyPointsMessages
import net.lazz.modules.voxypoints.service.VoxyPointsApi
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.inventory.ItemStack
import java.util.Locale

class EconomyConfigMenu(
    private val messages: VoxyPointsMessages,
    private val api: VoxyPointsApi
) {

    companion object {
        private const val SLOT_STATUS = 4
        private const val SLOT_START_BALANCE = 22
    }

    fun open(player: Player, moduleId: String, manager: ModuleService) {
        val controls = CoreMessageResolver(manager.plugin).smartInventory(player)

        val menu = SmartInventory(
            holderName = "voxypoints_economy",
            title = messages.message(player, "config_menu.economy_menu.title"),
            items = emptyList(),
            player = player,
            rows = 6,
            syncMode = SmartInventory.SyncMode.SYNCED,
            syncChannels = setOf("modules", "module:$moduleId"),
            backMenuAction = { ConfigOptionsMenu(messages, api).open(player, moduleId, manager) },
            closeName = controls.closeName,
            pageName = controls.pageName,
            prevPageName = controls.prevPageName,
            nextPageName = controls.nextPageName,
            backMenuName = controls.backMenuName,
            prevPageLore = controls.prevPageLore,
            nextPageLore = controls.nextPageLore,
            closeLore = controls.closeLore,
            backMenuLore = controls.backMenuLore
        )

        registerItems(menu, player, moduleId, manager)
        val reservedSlots = mutableSetOf(
            SLOT_STATUS,
            SLOT_START_BALANCE
        )
        reservedSlots.addAll(VoxyPointsMenuStyle.footerSlots(menu.rows))

        VoxyPointsMenuStyle.applyBackdrop(menu, reservedSlots)
        renderMenu(menu, player)
        menu.open()
    }

    private fun registerItems(
        menu: SmartInventory,
        player: Player,
        moduleId: String,
        manager: ModuleService
    ) {
        menu.setCustomItem(SLOT_STATUS, { buildStatusItem(player) })

        menu.setCustomItem(SLOT_START_BALANCE, { buildStartBalanceItem(player) }) { click ->
            when (click.click) {
                ClickType.LEFT -> adjustStartBalance(player, menu, 10)
                ClickType.RIGHT -> adjustStartBalance(player, menu, -10)
                ClickType.SHIFT_LEFT -> adjustStartBalance(player, menu, 100)
                ClickType.SHIFT_RIGHT -> adjustStartBalance(player, menu, -100)
                ClickType.MIDDLE -> promptStartBalance(player, moduleId, manager)
                else -> Unit
            }
        }
    }

    private fun renderMenu(
        menu: SmartInventory,
        player: Player
    ) {
        menu.updateItem(SLOT_STATUS, buildStatusItem(player))
        menu.updateItem(SLOT_START_BALANCE, buildStartBalanceItem(player))
    }

    private fun buildStatusItem(player: Player): ItemStack {
        return item(
            material = Material.PAPER,
            name = messages.message(player, "config_menu.economy_menu.status.name"),
            lore = messages.messageList(
                player,
                "config_menu.economy_menu.status.lore",
                "start_balance" to formatBalance(api.getStartBalance())
            )
        )
    }

    private fun buildStartBalanceItem(player: Player): ItemStack {
        val value = api.getStartBalance()

        return item(
            material = Material.EMERALD,
            name = messages.message(player, "config_menu.economy_menu.start_balance.name"),
            lore = messages.messageList(
                player,
                "config_menu.economy_menu.start_balance.lore",
                "start_balance" to formatBalance(value)
            )
        )
    }

    private fun adjustStartBalance(
        player: Player,
        menu: SmartInventory,
        delta: Int
    ) {
        val value = api.setStartBalance(api.getStartBalance() + delta)
        player.sendMessage(
            messages.message(
                player,
                "config_menu.messages.start_balance_updated",
                "start_balance" to formatBalance(value)
            )
        )
        renderMenu(menu, player)
    }

    private fun promptStartBalance(
        player: Player,
        moduleId: String,
        manager: ModuleService
    ) {
        player.closeInventory()
        api.requestInput(
            player,
            messages.message(player, "config_menu.economy_menu.start_balance.prompt")
        ) { actor, raw ->
            val value = raw.replace(".", "").replace(",", "").trim().toIntOrNull()

            if (value == null) {
                actor.sendMessage(messages.message(actor, "config_menu.messages.invalid_number"))
            } else {
                val balance = api.setStartBalance(value)
                actor.sendMessage(
                    messages.message(
                        actor,
                        "config_menu.messages.start_balance_updated",
                        "start_balance" to formatBalance(balance)
                    )
                )
            }

            Bukkit.getScheduler().runTask(api.plugin, Runnable {
                open(actor, moduleId, manager)
            })
        }
    }

    private fun formatBalance(value: Int): String {
        return String.format(Locale.US, "%,d", value).replace(',', '.')
    }

    private fun item(
        material: Material,
        name: String,
        lore: List<String>
    ): ItemStack {
        return ItemStack(material).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(name)
            meta.lore = lore
            itemMeta = meta
        }
    }
}
