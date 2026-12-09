package net.lazz.core.services.smartiventory

import net.lazz.api.service.SmartInventoryAdvancedApi
import net.lazz.api.service.SmartInventorySessionApi
import net.lazz.core.api.SmartInventoryScreenHandle
import org.bukkit.entity.Player
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.ItemStack
import java.util.ArrayDeque
import java.util.UUID

internal data class SmartInventoryRenderCell(
    val key: String,
    /** A snapshot token (normally an ItemStack); intentionally opaque for runtime-free diff tests. */
    val item: Any?,
    val handler: ((InventoryClickEvent) -> Unit)?,
    val reserved: Boolean = false
)

internal data class SmartInventoryRenderDiff(
    val itemSlots: Set<Int>,
    val handlerSlots: Set<Int>
) {
    val changedSlots: Set<Int> get() = itemSlots + handlerSlots
}

internal object SmartInventoryRenderDiffer {
    fun itemChanged(previous: Any?, next: Any?): Boolean = previous != next
    fun handlerChanged(previousKey: String?, nextKey: String?, previous: Any?, next: Any?, previousReserved: Boolean, nextReserved: Boolean): Boolean =
        previousKey != nextKey || previous !== next || previousReserved != nextReserved

    fun diff(
        previous: Map<Int, SmartInventoryRenderCell>,
        next: Map<Int, SmartInventoryRenderCell>
    ): SmartInventoryRenderDiff {
        val itemSlots = linkedSetOf<Int>()
        val handlerSlots = linkedSetOf<Int>()
        (previous.keys + next.keys).forEach { slot ->
            val old = previous[slot]
            val new = next[slot]
            if (itemChanged(old?.item, new?.item)) itemSlots += slot
            if (handlerChanged(old?.key, new?.key, old?.handler, new?.handler, old?.reserved ?: false, new?.reserved ?: false)) {
                handlerSlots += slot
            }
        }
        return SmartInventoryRenderDiff(itemSlots, handlerSlots)
    }
}

/** Bounded history also gives tests a Bukkit-free way to exercise push/replace/back semantics. */
internal class SmartInventoryHistory<T>(private val limit: Int = 16) {
    private val entries = ArrayDeque<T>()

    init { require(limit > 0) }

    val size: Int get() = entries.size

    fun push(entry: T) {
        entries.remove(entry)
        entries.addLast(entry)
        while (entries.size > limit) entries.removeFirst()
    }

    fun pop(): T? = if (entries.isEmpty()) null else entries.removeLast()

    fun remove(entry: T) { entries.remove(entry) }

    fun clear() = entries.clear()
}

internal class SmartInventorySessionImpl(
    player: Player,
    override val ownerId: String,
    private val onEmpty: (SmartInventorySessionImpl) -> Unit = {}
) : SmartInventorySessionApi {
    private val playerUuid = player.uniqueId
    private val screens = linkedSetOf<SmartInventory>()
    private val history = SmartInventoryHistory<SmartInventory>(16)
    private var current: SmartInventory? = null

    override val playerId: UUID get() = playerUuid
    override val isViewing: Boolean get() = current?.isViewing() == true
    override val currentScreen: String? get() = current?.screenId
    override val historySize: Int get() = history.size

    internal fun register(screen: SmartInventory) {
        screens += screen
        screen.attachSession(this, ownerId)
    }

    internal fun owns(screen: SmartInventory): Boolean = screen in screens && !screen.isDisposed

    internal fun openRoot(screen: SmartInventory) {
        requireOwned(screen)
        history.clear()
        current = screen
        screen.openFromSession()
    }

    internal fun onDirectOpen(screen: SmartInventory) {
        if (current === screen) return
        current?.takeIf { it.isViewing() }?.let(history::push)
        current = screen
    }

    override fun navigate(screen: SmartInventoryAdvancedApi) {
        val target = unwrap(screen)
        requireOwned(target)
        if (current === target) return
        current?.takeIf { it.isViewing() }?.let(history::push)
        current = target
        target.openFromSession()
    }

    override fun replace(screen: SmartInventoryAdvancedApi) {
        val target = unwrap(screen)
        requireOwned(target)
        current?.let(history::remove)
        current = target
        target.openFromSession()
    }

    override fun back(): Boolean {
        while (true) {
            val previous = history.pop() ?: return false
            if (!owns(previous)) continue
            current = previous
            previous.openFromSession()
            return true
        }
    }

    override fun close(preserveHistory: Boolean) {
        val closing = current
        current = null
        if (!preserveHistory) history.clear()
        closing?.closeFromSession()
    }

    override fun clearHistory() = history.clear()

    internal fun onClosed(screen: SmartInventory) {
        if (current === screen) {
            current = null
            history.clear()
        }
    }

    internal fun screenDisposed(screen: SmartInventory) {
        history.remove(screen)
        screens.remove(screen)
        if (current === screen) {
            current = null
            screen.closeFromSession()
        }
        if (screens.isEmpty()) onEmpty(this)
    }

    internal fun closeForQuit() {
        current = null
        history.clear()
        screens.toList().forEach(SmartInventory::dispose)
        screens.clear()
        onEmpty(this)
    }

    private fun requireOwned(screen: SmartInventory) {
        require(screen.playerId == playerId) { "A SmartInventory session cannot navigate another player's screen" }
        require(screen.ownerId.equals(ownerId, ignoreCase = true)) { "A SmartInventory session cannot navigate another module's screen" }
        check(owns(screen)) { "The target SmartInventory is closed or belongs to another session" }
    }

    private fun unwrap(api: SmartInventoryAdvancedApi): SmartInventory {
        val screen = (api as? SmartInventoryScreenHandle)?.smartInventory
            ?: throw IllegalArgumentException("The target screen is not managed by this LazzEngine Core")
        return screen
    }
}
