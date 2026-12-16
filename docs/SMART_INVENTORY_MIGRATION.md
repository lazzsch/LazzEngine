# Migrating custom inventory refresh workarounds

This guide is for consumers that currently rewrite slots in the open Bukkit inventory and call `Player.updateInventory()` to avoid the RC.2 `refresh()` reopen behavior. It uses the VoxyHolograms 0.1.0 admin menu as the motivating example. The VoxyHolograms project is not modified by this change. The complete RC3/RC4 capability reference and compiled examples are in [SMART_INVENTORY.md](SMART_INVENTORY.md).

## Before

The workaround kept the same holder open, cleared and refilled most of its slots, skipped the motor's center close slot (49 in a 54-slot menu), and forced a full inventory update. This coupled the module to Bukkit inventory internals, the engine's control layout, and a broad resync.

## After

Keep the menu model/provider in the module, then update it using the public advanced API. No raw `Player.openInventory`, holder checks, slot-49 exception, or `Player.updateInventory()` call is needed for content changes:

```kotlin
val inventory: SmartInventoryApi = context.createSmartInventory(/* existing arguments */)
val dynamic = inventory.advanced()
    ?: error("LazzEngine RC.3 is required for in-place updates")

dynamic.setInteractiveItemsProvider {
    listOf(
        SmartInventoryEntry("scale", scaleItem(scale)) {
            scale = (scale + 0.5).coerceAtMost(5.0)
            dynamic.updateItems()
        },
        SmartInventoryEntry("height", heightItem(height)) {
            height += 0.1
            dynamic.updateItems()
        }
    )
}

dynamic.open()
```

For static layouts or several related changes, batch changed slots:

```kotlin
dynamic.updateSlots {
    slot(SCALE_SLOT, scaleItem(scale), scaleHandler)
    slot(HEIGHT_SLOT, heightItem(height), heightHandler)
    clear(OBSOLETE_SLOT)
}
```

Use `dynamic.setHandler(slot, handler)` or `removeHandler(slot)` when behavior changes but the item does not. For a menu with multiple screens, create each screen from the same module context and use `dynamic.session.navigate(target.advanced()!!)`, `back()`, `replace(...)`, and `close()`.

`AUTO` (the new default for `refresh()`) updates a compatible open inventory in place. A page count, inventory size, or title change can require a real reopen. Use `refresh(IN_PLACE)` when reopening is unacceptable and inspect `REOPEN_REQUIRED`; use `REOPEN` only when a fresh client view is intentional. The Minecraft client cursor cannot be promised across an actual reopen.

All menu rendering and mutations must run on the Paper server thread. For async hologram/database results, hand the result back through the module's `TaskService`, verify the screen/session is still relevant, then update it. Provider-side filtering, search, sorting, translations, coordinates, rotation and appearance remain module domain state; SmartInventory owns only the view, slot diff and click dispatch.
