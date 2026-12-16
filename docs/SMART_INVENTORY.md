# SmartInventory dynamic rendering (RC.3)

## Why refresh used to flicker

In RC.2, `SmartInventory.refresh()` cleared and recreated every Bukkit inventory and called `open()`. `open()` called `Player.openInventory()` even when the player already viewed that screen. That sends a new open-window operation to the client, which can flicker and reset the cursor. Item updates also called `Player.updateInventory()` on any SmartInventory view, even if it was another screen.

RC.3 keeps the existing inventory and holder when the refreshed page count and page sizes are unchanged. It compares item stacks and calls `Inventory.setItem` only for slots whose contents differ. A size/page structure change uses a real reopen in `AUTO`; callers that require no reopen can use `IN_PLACE` and handle `REOPEN_REQUIRED`. `REOPEN` explicitly requests a new view. Bukkit does not expose a safe way to change every open inventory title in place, so a title/structure change may require reopening.

## Public usage

The RC.2 `SmartInventoryApi` binary contract stays unchanged. RC.3 adds `SmartInventoryAdvancedApi`; obtain it by casting through the helper so one source can still detect older engines:

```kotlin
import net.lazz.api.service.*

val advanced = inventory.advanced()
    ?: error("This operation requires LazzEngine RC.3 or newer")

advanced.setInteractiveItemsProvider {
    listOf(SmartInventoryEntry("scale", scaleItem()) { event ->
        scale = (scale + 0.5).coerceAtMost(5.0)
        advanced.updateItems()
    })
}
advanced.open()
// Later, on the Paper server thread:
advanced.refresh(SmartInventoryRefreshMode.AUTO)
```

For direct slot changes, including a handler-only replacement:

```kotlin
advanced.updateSlots {
    slot(20, scaleItem()) { scale = 1.5; advanced.updateItems() }
    slot(22, rotationItem(), rotationHandler)
    clear(24)
}
advanced.setHandler(20, replacementHandler)
advanced.removeHandler(22)
```

`updateSlots` batches the API-side mutations; Bukkit receives only changed `Inventory.setItem` updates. `clearSlot` removes the item and any click handler. Provider entries are keyed so handlers are rebuilt with provider output; entries removed from the output no longer keep active handlers. Pagination continues to use the existing styled slot map and previous/next buttons.

## Sessions and navigation

Inventories created by `ModuleContext.createSmartInventory` share a per-module, per-player session. Screens registered in that context can be navigated with:

```kotlin
advanced.session.navigate(nextScreen.advanced()!!)
advanced.session.back()
advanced.session.replace(homeScreen.advanced()!!)
advanced.session.close()
```

History is bounded to 16 screens. `back()` skips screens disposed by module resource cleanup. A navigation to another screen currently performs a real open; therefore cursor preservation is only guaranteed for compatible in-place content refreshes, not for navigation. Manual `open()` also updates the logical current screen.

## Safety and lifecycle

Inventory mutation and rendering must be called on Paper's server thread. Schedule work through the module's `TaskService` when originating from asynchronous work; never call Bukkit inventory methods directly from a future completion thread. The Core tracks the returned inventory as a module resource and disposes it on unload. The session is removed when its screens are disposed or its player disconnects.

Top-inventory clicks are cancelled before dispatch. Shift-clicks from the player inventory, offhand swaps, and drags touching the menu are blocked to prevent moving menu items. Ordinary clicks in the player's own inventory remain available. The center footer slot is reserved by the engine; use `setCloseControl` or the legacy center control API rather than writing to that slot.

`Inventory#setItem` is the normal synchronization path. The engine no longer sends a full `Player.updateInventory()` for routine content refreshes. `AUTO` reports `UPDATED_IN_PLACE`, `REOPENED`, `NOT_VIEWING`, or `REOPEN_REQUIRED` through its return value and `lastRefreshResult`.

Paper 1.21.8 and 1.21.10 were exercised with an API-only test module and Mineflayer. The probe confirmed stable holder/window identity across content refreshes, zero extra open-window events, zero close events during compatible refreshes, updated item display text, handler replacement, slot removal, and separate open/close events for navigate/back. Ten repeated clicks did not duplicate handlers. Expanding the paginated menu from one page to two produced exactly one additional open-window event in `AUTO`, confirming that only the incompatible page structure reopened.

### Measured refresh comparison

One controlled Paper 1.21.10 batch used the same API-only module compiled only against the RC.2 `SmartInventoryApi.refresh()` contract. It made 25 refresh calls after the initial open. RC.2 produced 26 client `windowOpen` events (initial open plus 25 refresh reopens), with 8.1764 ms total measured inside the server callback (327.056 µs/call). The RC.3 candidate produced one `windowOpen` event total, with 7.1372 ms for the 25 calls (285.488 µs/call). This is one batch per version, so it is indicative rather than a stable benchmark; it measured synchronous server-side time and client window-open events, not bytes per packet, memory, allocation counts, or multi-player throughput. No numerical memory/allocation claims are made.

A graphical Minecraft client was not available, so cursor pixel position was not visually inspected. The unchanged open-window event count and stable holder establish the server-side no-reopen path, but do not replace a GUI cursor check.

## Public contracts

```kotlin
interface SmartInventoryApi : AutoCloseable {
    fun setItemsProvider(provider: () -> List<ItemStack>)
    fun setCustomItem(slot: Int, item: ItemStack, action: ((InventoryClickEvent) -> Unit)? = null)
    fun setItemClickHandler(handler: (InventoryClickEvent, ItemStack, Int) -> Unit)
    fun setControlItem(slot: SmartInventorySlotApi, item: ItemStack, action: (InventoryClickEvent) -> Unit)
    fun refresh()
    fun updateItem(slot: Int, item: ItemStack)
    fun updateControlItem(slot: SmartInventorySlotApi, item: ItemStack)
    fun currentPage(): Int
    fun runLoadingProcess(
        loadingDuration: Long = 20,
        resultDuration: Long = 10,
        task: () -> CompletionStage<*>,
        onComplete: (Any?, Boolean) -> Unit = { _, _ -> }
    )
    fun animateLoading(duration: Long = 20)
    fun animateResult(success: Boolean, duration: Long = 10)
    fun open()
    fun isViewing(): Boolean
    fun refreshIfViewing(): Boolean
    fun inventory(): Inventory
}

fun SmartInventoryApi.advanced(): SmartInventoryAdvancedApi?
```

`SmartInventoryAdvancedApi` adds `refresh(mode)`, `renderInPlace()`, `updateItems()`,
`invalidate()`, `updateSlot`, `updateSlots`, handler helpers, interactive providers,
`setCloseControl`, `reservedSlots()` and the per-player `session`.
`SmartInventoryServiceApi.create(...)` is the raw service; modules should normally call
`context.createSmartInventory(...)` so ownership and resource tracking are automatic.

### Refresh modes

| Mode | Behavior |
|---|---|
| `AUTO` | Update in place when size/page/title are compatible; otherwise reopen |
| `IN_PLACE` | Never reopen; return `REOPEN_REQUIRED` if incompatible |
| `REOPEN` | Intentionally reopen an already visible view |

`SmartInventoryRefreshResult`: `UPDATED_IN_PLACE`, `REOPENED`, `NOT_VIEWING`,
`REOPEN_REQUIRED`. `lastRefreshResult` stores the latest result.

### Slots and reserved controls

Footer controls use `SmartInventorySlotApi` (`LEFT_3..RIGHT_3`). The center footer slot is
engine-owned; use `setCloseControl(...)` (advanced) or `setControlItem(CENTER, ...)`
instead of writing reserved slots. `reservedSlots()` returns the footer slots reserved by
the current view.

## Complete examples

### 1. Simple menu

```kotlin
val menu = context.createSmartInventory(
    holderName = "simple",
    title = "Simple menu",
    player = player,
    rows = 3
)
menu.setCustomItem(13, ItemStack(Material.PAPER)) {
    player.sendMessage("Clicked")
}
menu.open()
```

### 2. Paginated menu

```kotlin
val menu = context.createSmartInventory(
    holderName = "list",
    title = "Entries",
    player = player,
    items = entries.map { ItemStack(Material.NAME_TAG) },
    paginated = true,
    rows = 6
)
menu.open()
```

### 3. Callbacks

```kotlin
menu.setItemClickHandler { event, item, slot ->
    event.isCancelled = true
    player.sendMessage("Slot $slot: ${item.type}")
}
menu.setCustomItem(10, ItemStack(Material.LIME_DYE)) { event ->
    event.isCancelled = true
    player.sendMessage("Custom action")
}
```

### 4. Update one slot

```kotlin
val dynamic = menu.advanced() ?: return
dynamic.updateSlot(12, ItemStack(Material.DIAMOND), handler = {
    player.sendMessage("Diamond action")
})
```

### 5. Update multiple slots atomically

```kotlin
dynamic.updateSlots {
    slot(11, ItemStack(Material.EMERALD)) { player.sendMessage("Emerald") }
    slot(13, ItemStack(Material.GOLD_INGOT)) { player.sendMessage("Gold") }
    clear(15)
}
```

### 6. Replace providers

```kotlin
dynamic.setItemsProvider { currentItems.map { it.clone() } }
dynamic.setInteractiveItemsProvider {
    listOf(
        SmartInventoryEntry("refresh", ItemStack(Material.COMPASS)) { dynamic.updateItems() }
    )
}
dynamic.invalidate()
dynamic.updateItems()
```

### 7. In-place content refresh

```kotlin
val result = dynamic.refresh(SmartInventoryRefreshMode.IN_PLACE)
if (result == SmartInventoryRefreshResult.REOPEN_REQUIRED) {
    player.sendMessage("The menu structure changed; reopen it explicitly.")
}
```

`updateItems()` evaluates the current providers and applies one differential render. It
uses `AUTO`; use `refresh(IN_PLACE)` when a reopen must not happen.

### 8. Navigate between screens

```kotlin
val second = context.createSmartInventory(
    holderName = "second",
    title = "Second screen",
    player = player,
    rows = 3
)
dynamic.session.navigate(second.advanced() ?: return)
// later
dynamic.session.back()
```

Screens created for the same module and player share a bounded history (16 entries).
`replace(screen)` replaces the current screen without adding history.

### 9. Reserved controls

```kotlin
dynamic.setCloseControl(ItemStack(Material.BARRIER)) {
    dynamic.session.close()
}
val reserved = dynamic.reservedSlots()
```

Use `setCloseControl(null, null)` to restore the default icon while keeping the reserved
slot. Base API control items use `SmartInventorySlotApi`.

### 10. Close sessions

```kotlin
dynamic.session.close()              // clears history by default
dynamic.session.close(preserveHistory = true)
dynamic.session.clearHistory()
```

The Core also disposes module inventories and removes sessions on module unload or player
quit. Explicit close is useful when a module wants to end the flow earlier.

## Current scope and limits

The advanced provider accepts a list of keyed interactive entries; filtering, search, and sorting remain provider-owned and are applied when the provider is re-evaluated. It does not create a timer per player or item. `invalidate()` marks provider output for the next explicit update; it does not schedule a refresh. Native page controls and existing `SmartInventorySlotApi` behavior are retained. Session history is screen-level; arbitrary application state such as filter values remains owned by the module/provider.
