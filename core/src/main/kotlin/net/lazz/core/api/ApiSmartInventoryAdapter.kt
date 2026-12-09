package net.lazz.core.api

import net.lazz.api.service.SmartInventoryApi
import net.lazz.api.service.SmartInventorySlotApi
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.core.services.smartiventory.SmartInventorySessionImpl
import net.lazz.core.api.SmartInventoryScreenHandle
import net.lazz.api.service.SmartInventoryAdvancedApi
import net.lazz.api.service.SmartInventoryEntry
import net.lazz.api.service.SmartInventoryRefreshMode
import net.lazz.api.service.SmartInventoryRefreshResult
import net.lazz.api.service.SmartInventorySessionApi
import net.lazz.api.service.SmartInventoryUpdateScope
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.java.JavaPlugin
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

internal class ApiSmartInventoryAdapter(
    private val plugin: JavaPlugin,
    private val delegate: SmartInventory
) : SmartInventoryAdvancedApi, SmartInventoryScreenHandle {
    override val smartInventory: SmartInventory get() = delegate
    override lateinit var session: SmartInventorySessionApi
        internal set
    override val lastRefreshResult: SmartInventoryRefreshResult get() = delegate.lastRefreshResult
    override fun setItemsProvider(provider: () -> List<ItemStack>) = delegate.setItemsProvider(provider)
    override fun setCustomItem(slot: Int, item: ItemStack, action: ((InventoryClickEvent) -> Unit)?) =
        delegate.setCustomItem(slot, item, action)
    override fun setItemClickHandler(handler: (InventoryClickEvent, ItemStack, Int) -> Unit) =
        delegate.setItemClickHandler(handler)
    override fun setControlItem(slot: SmartInventorySlotApi, item: ItemStack, action: (InventoryClickEvent) -> Unit) =
        delegate.setControlItem(SmartInventory.SlotType.valueOf(slot.name), item, action)
    override fun refresh() = delegate.refresh()
    override fun refresh(mode: SmartInventoryRefreshMode) = delegate.refresh(mode)
    override fun renderInPlace() = delegate.renderInPlace()
    override fun updateItems() = delegate.updateItems()
    override fun invalidate() = delegate.invalidate()
    override fun updateSlot(slot: Int, item: ItemStack?, handler: ((InventoryClickEvent) -> Unit)?) =
        delegate.updateSlot(slot, item, handler)
    override fun updateSlots(update: SmartInventoryUpdateScope.() -> Unit) = delegate.updateSlots(update)
    override fun setHandler(slot: Int, handler: (InventoryClickEvent) -> Unit) = delegate.setHandler(slot, handler)
    override fun removeHandler(slot: Int) = delegate.removeHandler(slot)
    override fun clearHandlers() = delegate.clearHandlers()
    override fun clearHandlers(slots: Collection<Int>) = delegate.clearHandlers(slots)
    override fun clearSlot(slot: Int) = delegate.clearSlot(slot)
    override fun setInteractiveItemsProvider(provider: () -> List<SmartInventoryEntry>) =
        delegate.setInteractiveItemsProvider(provider)
    override fun setCloseControl(item: ItemStack?, action: ((InventoryClickEvent) -> Unit)?) =
        delegate.setCloseControl(item, action)
    override fun reservedSlots(): Set<Int> = delegate.reservedSlots()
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
