package net.lazz.core.services.smartiventory

import net.lazz.core.services.smartiventory.holder.SmartInventoryHolder
import org.bukkit.Bukkit
import org.bukkit.inventory.ItemFlag
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.scheduler.BukkitRunnable
import java.util.concurrent.CompletableFuture
import java.lang.ref.WeakReference
import net.lazz.api.service.SmartInventoryEntry
import net.lazz.api.service.SmartInventoryRefreshMode
import net.lazz.api.service.SmartInventoryRefreshResult
import net.lazz.api.service.SmartInventoryUpdateScope
import net.lazz.core.api.SmartInventoryScreenHandle

private data class SmartInventoryPageModel(
    val size: Int,
    val title: String,
    val items: Map<Int, ItemStack>,
    val keys: Map<Int, String>,
    val providerHandlers: Map<Int, (InventoryClickEvent) -> Unit>,
    val controlHandlers: Map<Int, (InventoryClickEvent) -> Unit>
)

class SmartInventory(
    private val holderName: String,
    private val title: String,
    private var items: List<ItemStack>,
    player: Player,
    private val isPaginated: Boolean = false,
    private val closeName: String = "§cFechar",
    private val pageName: String = "Página",
    private val prevPageName: String = "§ePágina Anterior",
    private val nextPageName: String = "§ePróxima Página",
    private val backMenuName: String = "§eVoltar ao Menu",
    private val prevPageLore: List<String>? = listOf("§7Clique para ir à página anterior"),
    private val nextPageLore: List<String>? = listOf("§7Clique para ir à próxima página"),
    private val closeLore: List<String>? = listOf("§7Clique para fechar o menu."),
    private val backMenuLore: List<String>? = listOf("§7Voltar ao menu anterior"),
    private var backMenuAction: (() -> Unit)? = null,
    val rows: Int = 6,
    private val syncMode: SyncMode = SyncMode.PRIVATE,
    private val syncChannels: Set<String> = emptySet()
) : SmartInventoryScreenHandle {

    private val playerRef = WeakReference(player)
    private val playerUuid = player.uniqueId
    private val player: Player get() = playerRef.get() ?: throw IllegalStateException("SmartInventory player is no longer connected")
    override val smartInventory: SmartInventory get() = this
    internal val playerId: java.util.UUID get() = playerUuid
    internal var ownerId: String = holderName.substringBefore(':')
        private set
    internal val isDisposed: Boolean get() = disposed
    internal val screenId: String get() = holderName
    internal var session: SmartInventorySessionImpl? = null
        private set
    internal var lastRefreshResult: SmartInventoryRefreshResult = SmartInventoryRefreshResult.NOT_VIEWING
        private set

    enum class SyncMode { PRIVATE, SYNCED }

    enum class SlotType { LEFT_3, LEFT_2, LEFT_1, LEFT, CENTER, RIGHT, RIGHT_1, RIGHT_2, RIGHT_3 }

    private val useCloseButton = backMenuAction == null

    private var itemClickHandler: ((InventoryClickEvent, ItemStack, Int) -> Unit)? = null

    private val customButtons = mutableMapOf<Int, Pair<() -> ItemStack, ((InventoryClickEvent) -> Unit)?>>()
    private val controlItems = mutableListOf<Triple<SlotType, () -> ItemStack, (InventoryClickEvent) -> Unit>>()
    private val controlHandlersByPage = mutableMapOf<Int, MutableMap<Int, (InventoryClickEvent) -> Unit>>()

    private var inventories: MutableList<Inventory> = mutableListOf()
    private var renderedPageTitles: List<String> = emptyList()
    private var currentPage = 0

    private var animationTask: BukkitRunnable? = null
    private var locked = false
    private var replacingView = false
    @Volatile private var disposed = false
    private var operationGeneration = 0L

    private var itemsProvider: (() -> List<ItemStack>)? = null
    private var interactiveItemsProvider: (() -> List<SmartInventoryEntry>)? = null
    private val providerHandlers = mutableMapOf<Int, ((InventoryClickEvent) -> Unit)>()
    private val providerHandlersByPage = mutableMapOf<Int, MutableMap<Int, (InventoryClickEvent) -> Unit>>()
    private val renderedHandlersByPage = mutableMapOf<Int, Map<Int, (InventoryClickEvent) -> Unit>>()
    private val renderedKeysByPage = mutableMapOf<Int, Map<Int, String>>()
    private val lastHandlerDiffByPage = mutableMapOf<Int, Set<Int>>()
    private val handlerOverrides = mutableMapOf<Int, ((InventoryClickEvent) -> Unit)?>()
    private var resolvedEntries: List<SmartInventoryEntry>? = null
    private val slotOverrides = mutableMapOf<Int, ItemStack?>()
    private var closeControl: Pair<ItemStack?, ((InventoryClickEvent) -> Unit)?>? = null
    private val resolvedSyncChannels = when (syncMode) {
        SyncMode.PRIVATE -> emptySet()
        SyncMode.SYNCED -> syncChannels
            .mapNotNull { channel ->
                channel.trim()
                    .takeIf { it.isNotEmpty() }
                    ?.lowercase()
            }
            .toSet()
            .ifEmpty { setOf(holderName.lowercase()) }
    }

    // ================= API =================

    fun setItemsProvider(provider: () -> List<ItemStack>) {
        requireServerThread()
        this.itemsProvider = provider
        invalidate()
    }

    fun setCustomItem(
        slot: Int,
        itemProvider: () -> ItemStack,
        action: ((InventoryClickEvent) -> Unit)? = null
    ) {

        requireServerThread()
        validateSlot(slot)

        customButtons[slot] = itemProvider to action

        ensureInventories()

        inventories.forEach { inv ->
            if (slot < inv.size) inv.setItem(slot, itemProvider())
            }
    }

    companion object {
        /** Optional diagnostics hook for provider/clone failures. */
        @Volatile
        var failureSink: ((Throwable, String, String?) -> Unit)? = null

        @JvmStatic
        fun createItem(material: Material, name: String? = null, lore: List<String>? = null): ItemStack {
            val item = ItemStack(material)
            val meta = item.itemMeta ?: return item

            name?.let { meta.setDisplayName(it) }
            lore?.let { meta.lore = it }

            clearFlags(meta)
            item.itemMeta = meta
            return item
        }

        private fun clearFlags(meta: ItemMeta) {
            meta.removeItemFlags(*ItemFlag.values())
        }
    }

    fun setItemClickHandler(handler: (InventoryClickEvent, ItemStack, Int) -> Unit) {
        requireServerThread()
        this.itemClickHandler = handler
    }

    fun setCustomItem(
        slot: Int,
        item: ItemStack,
        action: ((InventoryClickEvent) -> Unit)? = null
    ) {
        setCustomItem(slot, { item }, action)
    }

    fun setControlItem(type: SlotType, item: ItemStack, action: (InventoryClickEvent) -> Unit) {
        setControlItem(type, { item }, action)
    }

    fun setControlItem(type: SlotType, itemProvider: () -> ItemStack, action: (InventoryClickEvent) -> Unit) {
        requireServerThread()
        controlItems.removeAll { it.first == type }
        controlItems.add(Triple(type, itemProvider, action))

        ensureInventories()

        inventories.forEachIndexed { page, inv ->
            val slot = getFooterSlot(type, inv.size)

            if (slot < inv.size) {
                inv.setItem(slot, itemProvider())
                controlHandlersByPage.getOrPut(page) { mutableMapOf() }[slot] = action
            }
        }

    }

    fun refresh() { refresh(SmartInventoryRefreshMode.AUTO) }

    fun refresh(mode: SmartInventoryRefreshMode): SmartInventoryRefreshResult {
        requireServerThread()
        cancelAnimation()
        val previousPage = currentPage
        val wasViewing = isViewing()
        if (mode != SmartInventoryRefreshMode.REOPEN && inventories.isNotEmpty()) {
            val models = buildPageModels()
            val compatible = isCompatible(models)
            if (compatible) {
                models.indices.forEach { index -> applyInventoryDiff(inventories[index], models[index], index) }
                renderedPageTitles = models.map { it.title }
                currentPage = previousPage.coerceAtMost(inventories.lastIndex).coerceAtLeast(0)
                lastRefreshResult = if (wasViewing) SmartInventoryRefreshResult.UPDATED_IN_PLACE else SmartInventoryRefreshResult.NOT_VIEWING
                return lastRefreshResult
            }
            if (mode == SmartInventoryRefreshMode.IN_PLACE) {
                lastRefreshResult = SmartInventoryRefreshResult.REOPEN_REQUIRED
                return lastRefreshResult
            }
            inventories = materialize(models).toMutableList()
            renderedPageTitles = models.map { it.title }
        } else {
            val models = buildPageModels()
            inventories = materialize(models).toMutableList()
            renderedPageTitles = models.map { it.title }
        }
        currentPage = previousPage.coerceAtMost(inventories.lastIndex).coerceAtLeast(0)
        if (wasViewing || mode == SmartInventoryRefreshMode.REOPEN) {
            open()
            lastRefreshResult = SmartInventoryRefreshResult.REOPENED
        } else {
            lastRefreshResult = SmartInventoryRefreshResult.NOT_VIEWING
        }
        return lastRefreshResult
    }

    internal fun attachSession(session: SmartInventorySessionImpl, owner: String) {
        this.session = session
        this.ownerId = owner
    }
    internal fun openFromSession() = open()
    internal fun closeFromSession() { if (isViewing()) player.closeInventory() }

    fun renderInPlace(): Boolean {
        requireServerThread()
        ensureInventories()
        val models = buildPageModels()
        if (!isCompatible(models)) return false
        models.indices.forEach { applyInventoryDiff(inventories[it], models[it], it) }
        return true
    }

    fun updateItems(): SmartInventoryRefreshResult = refresh(SmartInventoryRefreshMode.AUTO)
    fun invalidate() { /* providers are evaluated on each explicit render */ }

    fun updateSlot(slot: Int, item: ItemStack?, handler: ((InventoryClickEvent) -> Unit)? = null) {
        requireServerThread()
        validateSlot(slot)
        slotOverrides[slot] = item?.clone()
        providerHandlers.remove(slot)
        providerHandlersByPage.values.forEach { it.remove(slot) }
        handlerOverrides[slot] = handler
        if (item == null) customButtons.remove(slot)
        else customButtons[slot] = ({ item.clone() }) to handler
        inventories.forEach { if (slot < it.size) it.setItem(slot, item?.clone()) }
    }

    fun updateSlots(update: SmartInventoryUpdateScope.() -> Unit) {
        val changes = linkedMapOf<Int, Pair<ItemStack?, ((InventoryClickEvent) -> Unit)?>>()
        val scope = object : SmartInventoryUpdateScope {
            override fun slot(slot: Int, item: ItemStack, handler: ((InventoryClickEvent) -> Unit)?) { changes[slot] = item to handler }
            override fun clear(slot: Int) { changes[slot] = null to null }
        }
        scope.update()
        changes.forEach { (slot, pair) -> updateSlot(slot, pair.first, pair.second) }
    }

    fun setHandler(slot: Int, handler: (InventoryClickEvent) -> Unit) { requireServerThread(); validateSlot(slot); handlerOverrides[slot] = handler; providerHandlers.remove(slot); providerHandlersByPage.values.forEach { it.remove(slot) } }
    fun removeHandler(slot: Int) { requireServerThread(); validateSlot(slot); handlerOverrides[slot] = null; customButtons[slot]?.let { customButtons[slot] = it.first to null }; providerHandlers.remove(slot); providerHandlersByPage.values.forEach { it.remove(slot) } }
    fun clearHandlers() { requireServerThread(); customButtons.replaceAll { _, value -> value.first to null }; providerHandlers.clear(); providerHandlersByPage.clear(); handlerOverrides.keys.toList().forEach { handlerOverrides[it] = null } }
    fun clearHandlers(slots: Collection<Int>) = slots.forEach(::removeHandler)
    fun clearSlot(slot: Int) = updateSlot(slot, null)
    fun setInteractiveItemsProvider(provider: () -> List<SmartInventoryEntry>) { requireServerThread(); interactiveItemsProvider = provider }
    fun setCloseControl(item: ItemStack?, action: ((InventoryClickEvent) -> Unit)?) {
        requireServerThread()
        closeControl = item?.clone() to action
        ensureInventories()
        inventories.forEach { inventory ->
            val center = getFooterSlot(SlotType.CENTER, inventory.size)
            inventory.setItem(center, item?.clone() ?: nav(Material.REDSTONE, closeName, closeLore))
        }
    }
    fun reservedSlots(): Set<Int> = inventories.map { it.size - 5 }.toSet().ifEmpty { setOf(rows.coerceIn(1,6) * 9 - 5) }
    private fun validateSlot(slot: Int) {
        val validSize = inventories.maxOfOrNull { it.size }?.let { slot < it } ?: (slot < 54)
        require(slot >= 0 && validSize) { "Invalid SmartInventory slot: $slot" }
        require(slot !in reservedSlots()) { "Slot $slot is reserved by SmartInventory" }
    }
    private fun requireServerThread() { check(Bukkit.isPrimaryThread()) { "SmartInventory Bukkit operations must run on the server thread; schedule them through TaskService." } }

    private fun isCompatible(models: List<SmartInventoryPageModel>): Boolean =
        models.size == inventories.size && models.indices.all { index ->
            models[index].size == inventories[index].size && models[index].title == renderedPageTitles.getOrNull(index)
        }

    private fun applyInventoryDiff(target: Inventory, model: SmartInventoryPageModel, page: Int) {
        val oldHandlers = renderedHandlersByPage[page].orEmpty()
        val oldKeys = renderedKeysByPage[page].orEmpty()
        val reserved = reservedSlots()
        val changedHandlers = linkedSetOf<Int>()
        val newHandlers = model.controlHandlers.toMutableMap()
        customButtons.forEach { (slot, pair) -> if (slot < target.size && pair.second != null) newHandlers[slot] = pair.second!! }
        closeControl?.second?.let { newHandlers[getFooterSlot(SlotType.CENTER, target.size)] = it }
        model.providerHandlers.forEach { (slot, handler) -> if (slot !in customButtons) newHandlers[slot] = handler }
        handlerOverrides.forEach { (slot, handler) -> if (slot < target.size) { if (handler == null) newHandlers.remove(slot) else newHandlers[slot] = handler } }
        for (slot in 0 until model.size) {
            val nextItem = model.items[slot]
            if (SmartInventoryRenderDiffer.itemChanged(target.getItem(slot), nextItem)) {
                target.setItem(slot, nextItem?.clone())
            }
            // Comparing callback identity is intentional: a handler may change with the same icon.
            if (SmartInventoryRenderDiffer.handlerChanged(
                oldKeys[slot], model.keys[slot], oldHandlers[slot], newHandlers[slot],
                slot in reserved, slot in reserved
            )) changedHandlers += slot
        }
        // Handler-only changes update the dispatch snapshot without forcing a visual slot packet.
        renderedHandlersByPage[page] = newHandlers
        renderedKeysByPage[page] = model.keys
        lastHandlerDiffByPage[page] = changedHandlers
        providerHandlersByPage[page] = model.providerHandlers.toMutableMap()
        controlHandlersByPage[page] = model.controlHandlers.toMutableMap()
    }

    fun updateItem(slot: Int, item: ItemStack) {
        requireServerThread()
        validateSlot(slot)
        val existing = customButtons[slot]

        if (existing != null) {
            customButtons[slot] = ({ item }) to existing.second
        } else {
            customButtons[slot] = ({ item }) to null
        }

        inventories.forEachIndexed { page, inv ->
            if (slot < inv.size) inv.setItem(slot, item)
        }

    }

    fun updateControlItem(type: SlotType, item: ItemStack) {
        requireServerThread()

        controlItems.replaceAll { (t, oldItem, action) ->
            if (t == type) Triple(type, { item }, action)
            else Triple(t, oldItem, action)
        }

        inventories.forEachIndexed { page, inv ->

            val slot = getFooterSlot(type, inv.size)

            if (slot < inv.size) {
                inv.setItem(slot, item)
                controlItems.firstOrNull { it.first == type }?.third?.let { controlHandlersByPage.getOrPut(page) { mutableMapOf() }[slot] = it }
            }
        }

    }

    fun getCurrentPage(): Int = currentPage

    // ================= PROVIDER =================

    private fun resolveItems(): List<ItemStack> {
        try {
            val entries = interactiveItemsProvider?.invoke()
            if (entries != null) {
                resolvedEntries = entries.map { it.copy(item = it.item.clone()) }
                return resolvedEntries!!.map { it.item }
            }
            resolvedEntries = null
            return (itemsProvider?.invoke() ?: items).map(ItemStack::clone)
        } catch (failure: Throwable) {
            failureSink?.invoke(failure, "SmartInventory", ownerId)
            throw failure
        }
    }

    // ================= LOADING =================

    fun <T> runLoadingProcess(
        plugin: JavaPlugin,
        loadingDuration: Long = 20L,
        resultDuration: Long = 10L,
        task: () -> CompletableFuture<T>,
        isSuccess: (T?) -> Boolean = { it != null },
        onComplete: (T?, Boolean) -> Unit = { _, _ -> }
    ) {

        requireServerThread()
        check(!disposed) { "SmartInventory has been disposed" }
        val generation = ++operationGeneration

        locked = true
        cancelAnimation()
        animateLoading(plugin, loadingDuration)

        object : BukkitRunnable() {
            override fun run() {
                if (disposed || generation != operationGeneration) {
                    cancel()
                    return
                }

                val future = try {
                    task()
                } catch (ex: Exception) {
                    ex.printStackTrace()
                    CompletableFuture.completedFuture(null)
                }

                future.whenComplete { result, error ->

                    val success = try {
                        error == null && isSuccess(result)
                    } catch (_: Exception) {
                        false
                    }

                    Bukkit.getScheduler().runTask(plugin, Runnable {

                        if (disposed || generation != operationGeneration) return@Runnable

                        animateResult(plugin, success, resultDuration)
                        onComplete(result, success)

                        object : BukkitRunnable() {
                            override fun run() {
                                if (!disposed && generation == operationGeneration) refresh()
                            }
                        }.runTaskLater(plugin, resultDuration * 5)
                    })
                }
            }
        }.runTaskLater(plugin, loadingDuration * 2)
    }

    // ================= ANIMATION =================

    fun animateLoading(plugin: JavaPlugin, duration: Long = 20L) {
        requireServerThread()
        cancelAnimation()

        val slots = getFooterSlots()
        if (slots.isEmpty()) return

        var index = 0

        animationTask = object : BukkitRunnable() {
            var ticks = 0

            override fun run() {
                if (ticks >= duration) {
                    finishAnimation()
                    cancel()
                    return
                }

                val active = slots[index % slots.size]

                slots.forEach { slot ->
                    val mat = if (slot == active) Material.LIME_STAINED_GLASS_PANE else Material.GRAY_STAINED_GLASS_PANE
                    val item = ItemStack(mat)

                    inventories.forEach { if (slot < it.size) it.setItem(slot, item) }
                }

                index++
                ticks++
            }
        }

        animationTask!!.runTaskTimer(plugin, 0L, 2L)
    }

    fun animateResult(plugin: JavaPlugin, success: Boolean, duration: Long = 10L) {
        requireServerThread()
        cancelAnimation()

        val slots = getFooterSlots()
        if (slots.isEmpty()) return

        val mat = if (success) Material.LIME_STAINED_GLASS_PANE else Material.RED_STAINED_GLASS_PANE

        animationTask = object : BukkitRunnable() {
            var ticks = 0
            var visible = true

            override fun run() {
                if (ticks >= duration) {
                    finishAnimation()
                    cancel()
                    return
                }

                val current = if (visible) mat else Material.GRAY_STAINED_GLASS_PANE

                slots.forEach { slot ->
                    val item = ItemStack(current)
                    inventories.forEach { if (slot < it.size) it.setItem(slot, item) }
                }

                visible = !visible
                ticks++
            }
        }

        animationTask!!.runTaskTimer(plugin, 0L, 5L)
    }

    // ================= BUILD =================

    private fun buildPageModels(): List<SmartInventoryPageModel> {
        val resolvedItems = resolveItems()

        fun finishPage(
            page: Int,
            size: Int,
            title: String,
            initial: Map<Int, ItemStack>,
            providerHandlers: Map<Int, (InventoryClickEvent) -> Unit> = emptyMap(),
            providerKeys: Map<Int, String> = emptyMap()
        ): SmartInventoryPageModel {
            val renderedItems = initial.toMutableMap()
            val controls = mutableMapOf<Int, (InventoryClickEvent) -> Unit>()
            controlItems.forEach { (type, itemProvider, action) ->
                val slot = getFooterSlot(type, size)
                if (slot in 0 until size) {
                    renderedItems[slot] = itemProvider().clone()
                    controls[slot] = action
                }
            }
            customButtons.forEach { (slot, pair) ->
                if (slot in 0 until size) renderedItems[slot] = pair.first().clone()
            }
            slotOverrides.forEach { (slot, item) ->
                if (slot in 0 until size) {
                    if (item == null) renderedItems.remove(slot) else renderedItems[slot] = item.clone()
                }
            }
            val activeProviderHandlers = providerHandlers.filterKeys { it !in customButtons && it !in handlerOverrides }
            val keys = renderedItems.keys.associateWithTo(mutableMapOf()) { "slot:$it" }
            providerKeys.filterKeys { it !in customButtons && it !in handlerOverrides }.forEach { (slot, key) -> keys[slot] = key }
            customButtons.keys.forEach { slot -> if (slot in renderedItems) keys[slot] = "custom:$slot" }
            slotOverrides.keys.forEach { slot -> if (slot in renderedItems) keys[slot] = "override:$slot" }
            return SmartInventoryPageModel(size, title, renderedItems, keys, activeProviderHandlers, controls)
        }

        if (resolvedItems.isEmpty()) {
            val size = rows.coerceIn(1, 6) * 9
            val initial = mutableMapOf<Int, ItemStack>()
            val center = getFooterSlot(SlotType.CENTER, size)
            initial[center] = closeControl?.first?.clone() ?: if (useCloseButton)
                nav(Material.REDSTONE, closeName, closeLore) else nav(Material.SPECTRAL_ARROW, backMenuName, backMenuLore)
            return listOf(finishPage(0, size, title, initial))
        }

        val previewRows = calculateRowsForPage(resolvedItems.size)
        val maxItemsPerPage = getStyledSlotMap(previewRows).size.coerceAtLeast(1)
        val paginationEnabled = isPaginated && resolvedItems.size > maxItemsPerPage
        val totalPages = if (!paginationEnabled) 1 else (resolvedItems.size + maxItemsPerPage - 1) / maxItemsPerPage
        val entries = resolvedEntries

        return List(totalPages) { page ->
            val start = page * maxItemsPerPage
            val end = (start + maxItemsPerPage).coerceAtMost(resolvedItems.size)
            val pageRows = calculateRowsForPage(end - start)
            val size = pageRows * 9
            val slots = getStyledSlotMap(pageRows)
            val initial = mutableMapOf<Int, ItemStack>()
            slots.forEachIndexed { index, slot ->
                if (start + index < end) initial[slot] = resolvedItems[start + index]
            }
            val left = getFooterSlot(SlotType.LEFT, size)
            val right = getFooterSlot(SlotType.RIGHT, size)
            if (paginationEnabled && page > 0) initial[left] = nav(Material.ARROW, prevPageName, prevPageLore)
            if (paginationEnabled && page < totalPages - 1) initial[right] = nav(Material.ARROW, nextPageName, nextPageLore)
            val center = getFooterSlot(SlotType.CENTER, size)
            initial[center] = closeControl?.first?.clone() ?: if (useCloseButton)
                nav(Material.REDSTONE, closeName, closeLore) else nav(Material.SPECTRAL_ARROW, backMenuName, backMenuLore)

            val handlers = mutableMapOf<Int, (InventoryClickEvent) -> Unit>()
            val keys = mutableMapOf<Int, String>()
            if (entries != null) {
                for (index in start until end) {
                    val slot = slots.getOrNull(index - start) ?: continue
                    entries.getOrNull(index)?.let { entry ->
                        keys[slot] = entry.key
                        entry.onClick?.let { handlers[slot] = it }
                    }
                }
            }
            finishPage(
                page,
                size,
                if (paginationEnabled) "$title §7($pageName ${page + 1})" else title,
                initial,
                handlers,
                keys
            )
        }
    }

    private fun materialize(models: List<SmartInventoryPageModel>): List<Inventory> {
        providerHandlersByPage.clear()
        controlHandlersByPage.clear()
        renderedHandlersByPage.clear()
        renderedKeysByPage.clear()
        lastHandlerDiffByPage.clear()
        return models.mapIndexed { page, model ->
        providerHandlersByPage[page] = model.providerHandlers.toMutableMap()
        controlHandlersByPage[page] = model.controlHandlers.toMutableMap()
        val holder = SmartInventoryHolder(holderName).apply { inventoryHandler = this@SmartInventory }
        Bukkit.createInventory(holder, model.size, model.title).also { inventory ->
            model.items.forEach { (slot, item) -> inventory.setItem(slot, item.clone()) }
        }
        }
    }

    private fun createInventories(): List<Inventory> {
        val models = buildPageModels()
        renderedPageTitles = models.map { it.title }
        return materialize(models)
    }

    private fun applyCustomButtons(inv: Inventory) {
        customButtons.forEach { (slot, pair) ->
            if (slot < inv.size) {
                inv.setItem(slot, pair.first())
            }
        }
    }

    private fun getFooterSlot(type: SlotType, size: Int): Int {
        val base = size - 9

        return when (type) {
            SlotType.LEFT_3 -> base
            SlotType.LEFT_2 -> base + 1
            SlotType.LEFT_1 -> base + 2

            SlotType.LEFT -> base + 3
            SlotType.CENTER -> base + 4
            SlotType.RIGHT -> base + 5

            SlotType.RIGHT_1 -> base + 6
            SlotType.RIGHT_2 -> base + 7
            SlotType.RIGHT_3 -> base + 8
        }
    }

    private fun calculateRowsForPage(count: Int): Int {
        if (!isPaginated) return rows.coerceIn(4, 6)
        return when {
            count <= 7 -> 4
            count <= 14 -> 5
            else -> 6
        }
    }

    private fun getStyledSlotMap(rows: Int): List<Int> = when (rows) {
        6 -> listOf(10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34)
        5 -> listOf(10,11,12,13,14,15,16,19,20,21,22,23,24,25)
        4 -> listOf(10,11,12,13,14,15,16)
        else -> emptyList()
    }

    private fun nav(mat: Material, name: String, lore: List<String>?): ItemStack {
        return createItem(mat, name, lore)
    }

    fun open() {
        requireServerThread()
        ensureInventories()
        session?.onDirectOpen(this)
        replacingView = true
        try {
            player.openInventory(inventories[currentPage])
        } finally {
            replacingView = false
        }
        syncTracking()
    }

    fun isViewing(): Boolean {
        requireServerThread()
        val currentPlayer = playerRef.get() ?: return false
        val top = currentPlayer.openInventory.topInventory
        val holder = top.holder as? SmartInventoryHolder ?: return false
        return holder.inventoryHandler === this && top === inventories.getOrNull(currentPage)
    }

    fun refreshIfViewing(): Boolean {
        if (!isViewing()) {
            return false
        }

        refresh()
        return true
    }

    fun getInventory(): Inventory {
        ensureInventories()
        return inventories[currentPage]
    }

    fun handleClose() {
        SmartInventorySyncRegistry.clear(player.uniqueId, this)
        if (!replacingView) session?.onClosed(this)
    }

    /** Releases scheduled animation work, sync tracking, and any open inventory view. */
    fun dispose() {
        requireServerThread()
        if (disposed) return
        disposed = true
        operationGeneration++
        cancelAnimation()
        SmartInventorySyncRegistry.clear(player.uniqueId, this)
        if (isViewing()) player.closeInventory()
        session?.screenDisposed(this)
        inventories.clear()
        customButtons.clear()
        slotOverrides.clear()
        handlerOverrides.clear()
        controlItems.clear()
        controlHandlersByPage.clear()
        itemsProvider = null
        interactiveItemsProvider = null
        providerHandlers.clear()
        providerHandlersByPage.clear()
        resolvedEntries = null
        itemClickHandler = null
        backMenuAction = null
    }

    fun handleClick(event: InventoryClickEvent) {

        val top = player.openInventory.topInventory
        if (!isViewing() || event.view.topInventory !== top) { event.isCancelled = true; return }
        if (event.clickedInventory !== top) {
            if (event.isShiftClick || event.click.name == "SWAP_OFFHAND" || event.action.name == "COLLECT_TO_CURSOR") event.isCancelled = true
            return
        }

        if (locked) {
            event.isCancelled = true
            return
        }

        event.isCancelled = true

        val slot = event.rawSlot
        val item = event.currentItem
        val size = top.size

        if (handlerOverrides.containsKey(slot)) {
            handlerOverrides[slot]?.invoke(event)
            return
        }
        if (customButtons.containsKey(slot)) {
            customButtons[slot]?.second?.invoke(event)
            return
        }
        controlHandlersByPage[currentPage]?.get(slot)?.let { it(event); return }
        (providerHandlersByPage[currentPage]?.get(slot) ?: providerHandlers[slot])?.let {
            it.invoke(event)
            return
        }

        val left = getFooterSlot(SlotType.LEFT, size)
        val center = getFooterSlot(SlotType.CENTER, size)
        val right = getFooterSlot(SlotType.RIGHT, size)

        when (slot) {
            center -> closeControl?.second?.let { it(event) } ?: if (useCloseButton) player.closeInventory() else backMenuAction?.invoke()
            left -> if (currentPage > 0) previousPage()
            right -> if (currentPage < inventories.lastIndex) nextPage()
            else -> if (item != null && !item.type.isAir) itemClickHandler?.invoke(event, item, slot)
        }
    }

    fun handleDrag(event: InventoryDragEvent) {
        if (event.rawSlots.any { it < event.view.topInventory.size }) event.isCancelled = true
    }

    private fun ensureInventories() {
        requireServerThread()
        if (inventories.isEmpty()) inventories = createInventories().toMutableList()
    }

    private fun syncTracking() {
        when (syncMode) {
            SyncMode.PRIVATE -> SmartInventorySyncRegistry.clear(player.uniqueId)
            SyncMode.SYNCED -> SmartInventorySyncRegistry.track(
                player = player,
                owner = this,
                channels = resolvedSyncChannels,
                isActive = { isViewing() },
                refresh = { refreshIfViewing() }
            )
        }
    }

    private fun cancelAnimation() {
        animationTask?.cancel()
        animationTask = null
    }

    private fun finishAnimation() {
        cancelAnimation()
        locked = false

        customButtons.forEach { (slot, pair) ->
            inventories.forEach { if (slot < it.size) it.setItem(slot, pair.first()) }
        }

    }

    private fun previousPage() { currentPage--; open() }
    private fun nextPage() { currentPage++; open() }

    private fun getFooterSlots(): List<Int> {
        ensureInventories()
        val size = inventories.first().size
        return (size - 9 until size).toList()
    }
}
