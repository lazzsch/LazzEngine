package net.lazz.core.api

import net.lazz.api.service.SmartInventoryApi
import net.lazz.api.service.SmartInventorySlotApi
import net.lazz.core.services.smartiventory.SmartInventory
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.java.JavaPlugin
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

internal class ApiSmartInventoryAdapter(
    private val plugin: JavaPlugin,
    private val delegate: SmartInventory
) : SmartInventoryApi {
    override fun setItemsProvider(provider: () -> List<ItemStack>) = delegate.setItemsProvider(provider)
    override fun setCustomItem(slot: Int, item: ItemStack, action: ((InventoryClickEvent) -> Unit)?) =
        delegate.setCustomItem(slot, item, action)
    override fun setItemClickHandler(handler: (InventoryClickEvent, ItemStack, Int) -> Unit) =
        delegate.setItemClickHandler(handler)
    override fun setControlItem(slot: SmartInventorySlotApi, item: ItemStack, action: (InventoryClickEvent) -> Unit) =
        delegate.setControlItem(SmartInventory.SlotType.valueOf(slot.name), item, action)
    override fun refresh() = delegate.refresh()
    override fun updateItem(slot: Int, item: ItemStack) = delegate.updateItem(slot, item)
    override fun updateControlItem(slot: SmartInventorySlotApi, item: ItemStack) =
        delegate.updateControlItem(SmartInventory.SlotType.valueOf(slot.name), item)
    override fun currentPage() = delegate.getCurrentPage()
    override fun runLoadingProcess(
        loadingDuration: Long,
        resultDuration: Long,
        task: () -> CompletionStage<*>,
        onComplete: (Any?, Boolean) -> Unit
    ) {
        delegate.runLoadingProcess(
            plugin,
            loadingDuration,
            resultDuration,
            task = {
                val result = CompletableFuture<Any?>()
                try {
                    task().whenComplete { value, failure ->
                        if (failure == null) result.complete(value) else result.completeExceptionally(failure)
                    }
                } catch (failure: Throwable) { result.completeExceptionally(failure) }
                result
            },
            onComplete = onComplete
        )
    }
    override fun animateLoading(duration: Long) = delegate.animateLoading(plugin, duration)
    override fun animateResult(success: Boolean, duration: Long) = delegate.animateResult(plugin, success, duration)
    override fun open() = delegate.open()
    override fun isViewing() = delegate.isViewing()
    override fun refreshIfViewing() = delegate.refreshIfViewing()
    override fun inventory(): Inventory = delegate.getInventory()
    override fun close() = delegate.dispose()
}
