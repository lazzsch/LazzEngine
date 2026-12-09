package net.lazz.core.api

import net.lazz.core.services.smartiventory.SmartInventory

/** Internal bridge used by the Core-owned navigation session. */
internal interface SmartInventoryScreenHandle {
    val smartInventory: SmartInventory
}
