package net.lazz.api.service

import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.ItemStack
import java.util.UUID

/** Strategy used when refreshed content no longer matches the currently open view. */
enum class SmartInventoryRefreshMode {
    /** Update the current view in place when size and title remain compatible; otherwise reopen it. */
    AUTO,

    /** Never reopen. Returns REOPEN_REQUIRED if the open view cannot be updated safely in place. */
    IN_PLACE,

    /** Reopen an already visible view intentionally, even if it could be rendered in place. */
    REOPEN
}

enum class SmartInventoryRefreshResult {
    UPDATED_IN_PLACE,
    REOPENED,
    NOT_VIEWING,
    REOPEN_REQUIRED
}

/** An interactive item emitted by a dynamic content provider. Keys identify logical entries across renders. */
data class SmartInventoryEntry(
    val key: String,
    val item: ItemStack,
    val onClick: ((InventoryClickEvent) -> Unit)? = null
)

/** Accumulates slot mutations so the engine can render their combined result once. */
interface SmartInventoryUpdateScope {
    fun slot(
        slot: Int,
        item: ItemStack,
        handler: ((InventoryClickEvent) -> Unit)? = null
    )

    fun clear(slot: Int)
}

/** Navigation and lifecycle state for the screens owned by one module and viewed by one player. */
interface SmartInventorySessionApi {
    val playerId: UUID
    val ownerId: String
    val isViewing: Boolean
    val currentScreen: String?
    val historySize: Int

    /** Pushes [screen] on this player's history. Compatible size/title screens may share the open Bukkit Inventory. */
    fun navigate(screen: SmartInventoryAdvancedApi)

    /** Replaces the current screen without adding it to history. */
    fun replace(screen: SmartInventoryAdvancedApi)

    /** Restores the latest still-valid screen, if any. */
    fun back(): Boolean

    /** Closes the visible view. History is cleared unless explicitly preserved. */
    fun close(preserveHistory: Boolean = false)

    fun clearHistory()
}

/**
 * Additive RC.3 capability interface. The RC.2 [SmartInventoryApi] remains unchanged so old
 * modules and custom implementations do not acquire new abstract methods.
 */
interface SmartInventoryAdvancedApi : SmartInventoryApi {
    val session: SmartInventorySessionApi
    val lastRefreshResult: SmartInventoryRefreshResult

    fun refresh(mode: SmartInventoryRefreshMode): SmartInventoryRefreshResult

    /** Renders provider and slot state without reopening; false means size/title changed. */
    fun renderInPlace(): Boolean

    /** Re-evaluates dynamic providers and applies their diff using AUTO strategy. */
    fun updateItems(): SmartInventoryRefreshResult

    /** Marks provider output stale; the next refresh evaluates it again. */
    fun invalidate()

    fun updateSlot(
        slot: Int,
        item: ItemStack?,
        handler: ((InventoryClickEvent) -> Unit)? = null
    )

    fun updateSlots(update: SmartInventoryUpdateScope.() -> Unit)

    fun setHandler(slot: Int, handler: (InventoryClickEvent) -> Unit)
    fun removeHandler(slot: Int)
    fun clearHandlers()
    fun clearHandlers(slots: Collection<Int>)
    fun clearSlot(slot: Int)

    /** Interactive providers replace the previous provider and its item handlers atomically. */
    fun setInteractiveItemsProvider(provider: () -> List<SmartInventoryEntry>)

    /** Customizes the engine-owned center footer control; null item restores its default icon, not slot ownership. */
    fun setCloseControl(
        item: ItemStack?,
        action: ((InventoryClickEvent) -> Unit)? = null
    )

    fun reservedSlots(): Set<Int>
}

/** Returns the additive dynamic capability when running against an RC.3-or-newer Core. */
fun SmartInventoryApi.advanced(): SmartInventoryAdvancedApi? = this as? SmartInventoryAdvancedApi
