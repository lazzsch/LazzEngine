package net.lazz.modules.sharkautopickup.hook

import net.brcdev.shopgui.ShopGuiPlusApi
import net.lazz.modules.sharkautopickup.service.AutoPickupService
import net.milkbowl.vault.economy.Economy
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.text.DecimalFormat
import java.util.HashSet

class ShopGUISellHook(
    private val economy: Economy,
    private val service: AutoPickupService
) {

    private val moneyFormat = DecimalFormat("#,##0.00")

    fun sell(player: Player, items: List<ItemStack>): List<ItemStack> {
        if (items.isEmpty()) {
            return items
        }

        service.debug("SELL start player=${player.name} stacks=${items.size} total=${items.sumOf { it.amount }}")

        val compacted = items.groupBy {
            it.type.name + ":" + (it.itemMeta?.hashCode() ?: 0)
        }.map { (_, list) ->
            val base = list.first().clone()
            base.amount = list.sumOf { it.amount }
            base
        }

        service.debug("SELL compacted stacks=${compacted.size} total=${compacted.sumOf { it.amount }}")

        var totalMoney = 0.0
        var totalItems = 0
        val types = HashSet<String>()
        val notSold = mutableListOf<ItemStack>()

        for (item in compacted) {
            val cleanItem = item.clone()
            cleanItem.itemMeta = null

            val stackPrice = resolveSellPrice(player, cleanItem)

            service.debug("SELL item ${item.type} x${item.amount} stackPrice=$stackPrice")

            if (stackPrice <= 0) {
                notSold.add(item.clone())
                continue
            }

            totalMoney += stackPrice
            totalItems += item.amount
            types.add(item.type.name)
        }

        service.debug("SELL total money=$totalMoney items=$totalItems")

        if (totalMoney <= 0) {
            return items
        }

        val response = economy.depositPlayer(player, totalMoney)
        if (!response.transactionSuccess()) {
            service.debug("SELL deposit failed player=${player.name} money=$totalMoney")
            return items
        }

        sendSellActionBar(
            player = player,
            money = totalMoney,
            amount = totalItems,
            itemName = if (types.size == 1) types.first() else null
        )

        return notSold
    }

    private fun resolveSellPrice(player: Player, item: ItemStack): Double {
        val playerPrice = try {
            ShopGuiPlusApi.getItemStackPriceSell(player, item)
        } catch (ex: Exception) {
            service.debug("SELL player price error item=${item.type} player=${player.name}: ${ex.message}")
            -1.0
        }

        if (playerPrice > 0) {
            return playerPrice
        }

        val fallbackPrice = try {
            ShopGuiPlusApi.getItemStackPriceSell(item)
        } catch (ex: Exception) {
            service.debug("SELL fallback price error item=${item.type}: ${ex.message}")
            -1.0
        }

        if (fallbackPrice > 0) {
            service.debug("SELL fallback price item=${item.type} player=${player.name} price=$fallbackPrice")
        }

        return fallbackPrice
    }

    private fun sendSellActionBar(
        player: Player,
        money: Double,
        amount: Int,
        itemName: String?
    ) {
        val path = if (itemName == null) {
            "sell.actionbar.mixed"
        } else {
            "sell.actionbar.single"
        }

        val formattedItem = itemName
            ?.lowercase()
            ?.replace("_", " ")
            ?: ""

        val message = service.getMessage(
            player.uniqueId,
            path,
            "amount" to amount,
            "money" to moneyFormat.format(money),
            "item" to formattedItem
        )

        service.sendActionBarRaw(player, message)
    }
}
