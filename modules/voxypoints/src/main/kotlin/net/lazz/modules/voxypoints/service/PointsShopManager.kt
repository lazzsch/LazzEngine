package net.lazz.modules.voxypoints.service

import net.lazz.core.Core
import net.lazz.core.services.module.api.ModuleAPI
import net.lazz.core.services.smartiventory.SmartInventory
import net.lazz.core.services.user.User
import net.lazz.core.services.user.UserService
import net.lazz.modules.voxypoints.VoxyPointsMessages
import net.lazz.modules.voxypoints.menu.VoxyPointsMenuStyle
import net.lazz.modules.voxypoints.model.ShopProduct
import net.lazz.modules.voxypoints.session.VoxyPointsInputSession
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.scheduler.BukkitTask
import java.util.concurrent.ConcurrentHashMap
import java.util.UUID
import kotlin.math.roundToInt

class PointsShopManager(
    private val plugin: Core,
    private val userService: UserService,
    private val settings: VoxyPointsSettingsService,
    private val pointsManager: PointsManager,
    private val messages: VoxyPointsMessages
) {

    private val npcModuleId = "voxynpc"
    private val npcId = "voxypoints-shop"
    private val config = settings.config
    private val productsBySlot = ConcurrentHashMap<Int, ShopProduct>()
    private val productsById = ConcurrentHashMap<String, ShopProduct>()
    private val pendingInputs = ConcurrentHashMap<UUID, PendingInput>()

    private companion object {
        private const val SLOT_BALANCE = 4
        private const val SLOT_NO_PRODUCTS = 13
        private const val SLOT_PRODUCT_ITEMS = 20
        private const val SLOT_PRODUCT_BUY = 22
        private const val SLOT_PRODUCT_INFO = 24
    }

    private data class PendingInput(
        val timeoutTask: BukkitTask,
        val session: VoxyPointsInputSession,
        val handler: (Player, String) -> Unit
    )

    init {
        settings.reloadConfig()
        loadProductsFromConfig()
    }

    fun reload() {
        settings.info("Reloading VoxyPoints config.")
        settings.reloadConfig()
        loadProductsFromConfig()
        syncNpcFromConfig()
    }

    fun reloadLanguages() {
        settings.info("Reloading VoxyPoints languages.")
        settings.reloadLanguages()
        refreshNpcHologram()
    }

    fun reloadAll() {
        settings.info("Reloading VoxyPoints config and languages.")
        settings.reloadLanguages()
        reload()
    }

    fun requestInput(
        player: Player,
        prompt: String,
        timeoutTicks: Long = 20L * 60L,
        handler: (Player, String) -> Unit
    ): Boolean {
        cancelInput(player.uniqueId, notify = false)

        val session = VoxyPointsInputSession(plugin, player, this)
        val timeoutTask = Bukkit.getScheduler().runTaskLater(plugin, Runnable {
            val pending = pendingInputs.remove(player.uniqueId) ?: return@Runnable
            runCatching { pending.timeoutTask.cancel() }

            if (player.isOnline) {
                player.sendMessage(messages.message(player, "input.messages.timeout"))
            }

            Bukkit.getScheduler().runTask(plugin, Runnable {
                pending.session.finish()
            })
        }, timeoutTicks.coerceAtLeast(20L))

        pendingInputs[player.uniqueId] = PendingInput(
            timeoutTask = timeoutTask,
            session = session,
            handler = handler
        )

        session.start()

        if (!session.isActive()) {
            pendingInputs.remove(player.uniqueId)?.timeoutTask?.cancel()
            return false
        }

        player.sendMessage(prompt)
        return true
    }

    fun acceptInput(uuid: UUID, raw: String): Boolean {
        val normalized = raw.trim()
        if (normalized.isBlank()) return false

        if (normalized.equals("cancel", true)) {
            cancelInput(uuid)
            return true
        }

        val pending = pendingInputs.remove(uuid) ?: return false
        pending.timeoutTask.cancel()

        Bukkit.getScheduler().runTask(plugin, Runnable {
            try {
                pending.session.finish()
            } finally {
                val player = Bukkit.getPlayer(uuid)
                if (player != null) {
                    pending.handler(player, normalized)
                }
            }
        })

        return true
    }

    fun cancelInput(
        uuid: UUID,
        notify: Boolean = true,
        finishSession: Boolean = true
    ): Boolean {
        val pending = pendingInputs.remove(uuid) ?: return false
        pending.timeoutTask.cancel()
        val player = Bukkit.getPlayer(uuid)

        val task = Runnable {
            if (finishSession) {
                pending.session.finish()
            }

            if (notify && player != null) {
                player.sendMessage(messages.message(player, "input.messages.cancelled"))
            }
        }

        if (Bukkit.isPrimaryThread()) {
            task.run()
        } else {
            Bukkit.getScheduler().runTask(plugin, task)
        }

        return true
    }

    fun clearPendingInputs() {
        pendingInputs.keys.toList().forEach { cancelInput(it, notify = false, finishSession = true) }
        pendingInputs.clear()
    }

    fun refreshNpc() {
        syncNpcFromConfig()
    }

    fun refreshNpcHologram() {
        if (!isNpcModuleReady()) {
            return
        }

        val npcExists = runCatching {
            ModuleAPI.callAs<Boolean>(npcModuleId, "exists", npcId) == true
        }.getOrDefault(false)

        if (!npcExists) {
            settings.debug("Shop NPC does not exist yet. Performing a full sync before hologram refresh.")
            syncNpcFromConfig()
            return
        }

        val hologramEnabled = settings.isNpcHologramEnabled()
        val hologramLinesByLanguage = resolveHologramLinesByLanguage(hologramEnabled)
        val hologramOffset = settings.getNpcHologramOffset()

        settings.debug(
            "Refreshing shop NPC hologram only for '$npcId': " +
                    "enabled=$hologramEnabled " +
                    "offset=${formatOffset(hologramOffset)} languages=${hologramLinesByLanguage.keys.joinToString()}"
        )

        runCatching {
            ModuleAPI.call(
                npcModuleId,
                "updateLocalizedHologram",
                npcId,
                hologramLinesByLanguage,
                hologramOffset
            )
        }.onFailure { ex ->
            settings.warn("Failed to refresh shop NPC hologram: ${ex.message}")
        }
    }

    fun getPlayerLanguage(player: Player): String {
        return userService.getLanguage(player.uniqueId)
    }

    fun openMainMenu(player: Player) {
        if (!ensureShopEnabled(player)) {
            return
        }

        settings.info("Opening main shop menu for ${player.name}.")

        val user = resolveUser(player) ?: return
        val title = messages.message(player, "menu.title")

        val menu = SmartInventory(
            holderName = "voxypoints-main",
            title = title,
            items = emptyList(),
            player = player,
            rows = 6,
            closeName = messages.message(player, "menu.close.name"),
            closeLore = messages.messageList(player, "menu.close.lore")
        )

        menu.setCustomItem(SLOT_BALANCE, { buildBalanceItem(player, user) })

        if (productsBySlot.isEmpty()) {
            menu.setCustomItem(SLOT_NO_PRODUCTS, { buildNoProductsItem(player) })
        }

        productsBySlot.values
            .sortedBy { it.slot }
            .forEach { product ->
                if (!isPlayableSlot(product.slot)) {
                    settings.warn("Ignoring product '${product.id}' at reserved slot ${product.slot}.")
                    return@forEach
                }

                menu.setCustomItem(
                    product.slot,
                    {
                        product.toMenuItem(
                            priceText = pointsManager.formatPoints(product.price, false),
                            itemCount = product.giveItems.size
                        )
                    }
                ) {
                    openLater {
                        openProductMenu(player, product.slot)
                    }
                }
            }

        val reservedSlots = mutableSetOf(SLOT_BALANCE)
        if (productsBySlot.isEmpty()) {
            reservedSlots.add(SLOT_NO_PRODUCTS)
        }
        reservedSlots.addAll(productsBySlot.values.map { it.slot })
        reservedSlots.addAll(VoxyPointsMenuStyle.footerSlots(menu.rows))

        VoxyPointsMenuStyle.applyBackdrop(menu, reservedSlots)
        menu.open()
    }

    fun openProductMenu(player: Player, slot: Int) {
        if (!ensureShopEnabled(player)) {
            return
        }

        val product = productsBySlot[slot] ?: run {
            messages.send(player, "shop.product.not_found")
            return
        }

        val user = resolveUser(player) ?: return
        val balanceText = pointsManager.formatPoints(pointsManager.getBalance(user), true)
        val priceText = pointsManager.formatPoints(product.price, false)
        val title = messages.message(
            player,
            "menu.product.title",
            "name" to product.name,
            "price" to priceText
        )

        val menu = SmartInventory(
            holderName = "voxypoints-product-${product.id.lowercase()}",
            title = title,
            items = emptyList(),
            player = player,
            rows = 6,
            closeName = messages.message(player, "menu.close.name"),
            closeLore = messages.messageList(player, "menu.close.lore"),
            backMenuName = messages.message(player, "menu.back.name"),
            backMenuLore = messages.messageList(player, "menu.back.lore"),
            backMenuAction = {
                openLater {
                    openMainMenu(player)
                }
            }
        )

        menu.setCustomItem(SLOT_BALANCE, { buildBalanceItem(player, user) })
        menu.setCustomItem(SLOT_PRODUCT_ITEMS, { buildItemsButton(player, product) }) {
            openLater {
                openProductItemsMenu(player, slot)
            }
        }
        menu.setCustomItem(SLOT_PRODUCT_BUY, { buildBuyItem(player, product, balanceText, priceText) }) {
            purchaseProduct(player, slot)
        }
        menu.setCustomItem(SLOT_PRODUCT_INFO, { buildProductInfoItem(player, product, priceText) })

        val reservedSlots = mutableSetOf(
            SLOT_BALANCE,
            SLOT_PRODUCT_ITEMS,
            SLOT_PRODUCT_BUY,
            SLOT_PRODUCT_INFO
        )
        reservedSlots.addAll(VoxyPointsMenuStyle.footerSlots(menu.rows))

        VoxyPointsMenuStyle.applyBackdrop(menu, reservedSlots)

        menu.open()
    }

    fun openProductItemsMenu(player: Player, slot: Int) {
        if (!ensureShopEnabled(player)) {
            return
        }

        val product = productsBySlot[slot] ?: run {
            messages.send(player, "shop.product.not_found")
            return
        }

        val title = messages.message(
            player,
            "menu.items.title",
            "name" to product.name
        )

        val menu = SmartInventory(
            holderName = "voxypoints-items-${product.id.lowercase()}",
            title = title,
            items = product.giveItems.map { it.clone() },
            player = player,
            isPaginated = true,
            rows = 6,
            closeName = messages.message(player, "menu.close.name"),
            closeLore = messages.messageList(player, "menu.close.lore"),
            backMenuName = messages.message(player, "menu.back.name"),
            backMenuLore = messages.messageList(player, "menu.back.lore"),
            backMenuAction = {
                openLater {
                    openProductMenu(player, slot)
                }
            },
            pageName = messages.message(player, "menu.page.name"),
            prevPageName = messages.message(player, "menu.prev.name"),
            nextPageName = messages.message(player, "menu.next.name"),
            prevPageLore = messages.messageList(player, "menu.prev.lore"),
            nextPageLore = messages.messageList(player, "menu.next.lore")
        )

        menu.open()
    }

    fun purchaseProduct(player: Player, slot: Int): Boolean {
        if (!ensureShopEnabled(player)) {
            return false
        }

        val user = resolveUser(player) ?: return false
        val product = productsBySlot[slot] ?: run {
            messages.send(player, "shop.product.not_found")
            return false
        }

        val currentBalance = pointsManager.getBalance(user)
        if (currentBalance < product.price) {
            messages.send(
                player,
                "shop.purchase.insufficient",
                "price" to pointsManager.formatPoints(product.price, true),
                "balance" to pointsManager.formatPoints(currentBalance, true)
            )
            return false
        }

        val newBalance = pointsManager.purchase(
            user = user,
            amount = product.price,
            reason = "Compra de ${product.id}"
        ) ?: return false

        settings.info("Player ${player.name} purchased '${product.id}' for ${product.price}.")

        giveItems(player, product.giveItems)
        runCommands(player, product.commands)

        messages.send(
            player,
            "shop.purchase.success",
            "name" to product.name,
            "price" to pointsManager.formatPoints(product.price, true),
            "balance" to pointsManager.formatPoints(newBalance, true)
        )

        player.closeInventory()
        return true
    }

    fun setNpcLocation(player: Player): Boolean {
        val location = player.location
        val world = location.world ?: return false

        config.set("shop.npc.location.world", world.name)
        config.set("shop.npc.location.x", location.x)
        config.set("shop.npc.location.y", location.y)
        config.set("shop.npc.location.z", location.z)
        config.save()

        settings.debug(
            "Shop NPC location set by ${player.name} at ${world.name} " +
                    "(${location.x}, ${location.y}, ${location.z})."
        )
        syncNpcFromConfig()

        return true
    }

    fun shutdown() {
        clearPendingInputs()
        removeNpc()
    }

    fun getProduct(id: String): ShopProduct? {
        return productsById[id.lowercase()]
    }

    fun getProducts(): List<ShopProduct> {
        return productsBySlot.values.sortedBy { it.slot }
    }

    private fun loadProductsFromConfig() {
        productsBySlot.clear()
        productsById.clear()

        val section = config.get().getConfigurationSection("shop.products")
        if (section == null) {
            settings.warn("No shop.products section found in config.")
            return
        }

        var loaded = 0

        for (productId in section.getKeys(false)) {
            val path = "shop.products.$productId"

            val slot = config.get().getInt("$path.slot", -1)
            if (!isPlayableSlot(slot)) {
                settings.warn("Product '$productId' has invalid or reserved slot: $slot")
                continue
            }

            val name = colorize(config.get().getString("$path.name") ?: productId)
            val price = config.get().getDouble("$path.price", 0.0)
                .roundToInt()
                .coerceAtLeast(0)

            val materialName = config.get().getString("$path.material")?.trim()?.uppercase()
                ?: "DIAMOND"
            val material = Material.getMaterial(materialName) ?: Material.DIAMOND

            val lore = config.get().getStringList("$path.lore")
                .map(::colorize)

            val giveItems = config.get().getStringList("$path.items")
                .mapNotNull(::parseItemStack)

            val commands = config.get().getStringList("$path.commands")
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            val product = ShopProduct(
                id = productId,
                slot = slot,
                name = name,
                price = price,
                displayItem = ItemStack(material),
                lore = lore,
                giveItems = giveItems,
                commands = commands
            )

            productsBySlot[slot] = product
            productsById[productId.lowercase()] = product
            loaded++
        }

        settings.info("Loaded $loaded shop product(s).")
    }

    private fun syncNpcFromConfig() {
        if (!settings.isShopEnabled()) {
            settings.debug("Shop disabled in config. Removing NPC and skipping sync.")
            removeNpc()
            return
        }

        if (!isNpcModuleReady()) {
            settings.debug("voxynpc module is not ready. Skipping shop NPC sync.")
            return
        }

        val location = resolveNpcLocation()
        if (location == null) {
            removeNpc()
            return
        }

        val npcName = colorize(settings.getNpcName())
        val spawnDistance = settings.getNpcSpawnDistance()
        val despawnDistance = settings.getNpcDespawnDistance()
        val hologramOffset = settings.getNpcHologramOffset()
        val hologramEnabled = settings.isNpcHologramEnabled()
        val hologramLinesByLanguage = resolveHologramLinesByLanguage(hologramEnabled)
        val handler: (Player) -> Unit = { player ->
            settings.debug("Shop NPC clicked by ${player.name}.")
            openMainMenu(player)
        }

        settings.debug(
            "Syncing shop NPC '$npcId' at ${location.world?.name ?: "unknown"} " +
                    "(${location.x}, ${location.y}, ${location.z}) " +
                    "spawn=$spawnDistance despawn=$despawnDistance " +
                    "hologram=$hologramEnabled offset=${formatOffset(hologramOffset)} " +
                    "languages=${hologramLinesByLanguage.keys.joinToString()}"
        )

        runCatching {
            if (hologramEnabled) {
                ModuleAPI.call(
                    npcModuleId,
                    "createIdWithLocalizedHologram",
                    npcId,
                    npcName,
                    location,
                    hologramLinesByLanguage,
                    spawnDistance,
                    despawnDistance,
                    hologramOffset
                )
            } else {
                ModuleAPI.call(npcModuleId, "createId", npcId, npcName, location, spawnDistance, despawnDistance)
            }
            ModuleAPI.call(npcModuleId, "onInteract", npcId, handler)
            ModuleAPI.call(npcModuleId, "refreshVisibility", npcId)
        }.onFailure { ex ->
            settings.warn("Failed to sync shop NPC: ${ex.message}")
        }
    }

    private fun removeNpc() {
        if (!isNpcModuleReady()) {
            return
        }

        settings.debug("Removing shop NPC '$npcId'.")

        runCatching {
            ModuleAPI.call(npcModuleId, "remove", npcId)
        }.onFailure { ex ->
            settings.warn("Failed to remove shop NPC: ${ex.message}")
        }
    }

    private fun isNpcModuleReady(): Boolean {
        if (!ModuleAPI.has(npcModuleId)) {
            return false
        }

        return runCatching {
            ModuleAPI.callAs<Boolean>(npcModuleId, "isStarted") == true
        }.getOrDefault(false)
    }

    fun isHologramBackendReady(): Boolean {
        if (!isNpcModuleReady()) {
            return false
        }

        return runCatching {
            ModuleAPI.callAs<Boolean>(npcModuleId, "isHologramBackendReady") == true
        }.getOrDefault(false)
    }

    private fun resolveHologramLinesByLanguage(hologramEnabled: Boolean): Map<String, List<Any?>> {
        if (!hologramEnabled) {
            return emptyMap()
        }

        return settings.getNpcHologramLinesByLanguage()
            .filterValues { it.isNotEmpty() }
    }

    private fun formatOffset(value: Double): String {
        return String.format(java.util.Locale.US, "%.2f", value)
    }

    fun getNpcLocation(): Location? {
        return resolveNpcLocation(logMissingWorld = false)
    }

    private fun resolveNpcLocation(logMissingWorld: Boolean = true): Location? {
        val npcPath = "shop.npc.location"
        val worldName = config.get().getString("$npcPath.world")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null

        val world = Bukkit.getWorld(worldName) ?: run {
            if (logMissingWorld) {
                settings.warn("NPC world '$worldName' not found.")
            }
            return null
        }

        val x = config.get().getDouble("$npcPath.x")
        val y = config.get().getDouble("$npcPath.y")
        val z = config.get().getDouble("$npcPath.z")
        return Location(world, x, y, z)
    }

    private fun buildBalanceItem(
        player: Player,
        user: User
    ): ItemStack {
        val balance = pointsManager.getBalance(user)
        val formatted = pointsManager.formatPoints(balance, true)

        return createItem(
            material = Material.EMERALD,
            name = messages.message(
                player,
                "menu.balance.name",
                "balance" to formatted
            ),
            lore = messages.messageList(
                player,
                "menu.balance.lore",
                "balance" to formatted,
                "raw" to balance
            )
        )
    }

    private fun buildNoProductsItem(player: Player): ItemStack {
        return createItem(
            material = Material.BARRIER,
            name = messages.message(player, "menu.no_products.name"),
            lore = messages.messageList(player, "menu.no_products.lore")
        )
    }

    private fun buildItemsButton(
        player: Player,
        product: ShopProduct
    ): ItemStack {
        return createItem(
            material = Material.CHEST,
            name = messages.message(
                player,
                "menu.product.items.name",
                "name" to product.name
            ),
            lore = messages.messageList(
                player,
                "menu.product.items.lore",
                "name" to product.name,
                "items" to product.giveItems.size
            )
        )
    }

    private fun buildBuyItem(
        player: Player,
        product: ShopProduct,
        balanceText: String,
        priceText: String
    ): ItemStack {
        return createItem(
            material = Material.EMERALD,
            name = messages.message(
                player,
                "menu.product.buy.name",
                "price" to priceText
            ),
            lore = messages.messageList(
                player,
                "menu.product.buy.lore",
                "price" to priceText,
                "balance" to balanceText,
                "name" to product.name
            )
        )
    }

    @Suppress("DEPRECATION")
    private fun buildProductInfoItem(
        player: Player,
        product: ShopProduct,
        priceText: String
    ): ItemStack {
        return product.toMenuItem(priceText, product.giveItems.size).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName(messages.message(
                player,
                "menu.product.info.name",
                "name" to product.name
            ))
            meta.lore = messages.messageList(
                player,
                "menu.product.info.lore",
                "id" to product.id,
                "name" to product.name,
                "price" to priceText,
                "items" to product.giveItems.size,
                "commands" to product.commands.size
            )
            itemMeta = meta
        }
    }

    private fun createItem(
        material: Material,
        name: String,
        lore: List<String>
    ): ItemStack {
        return SmartInventory.createItem(material, name, lore)
    }

    private fun runCommands(
        player: Player,
        commands: List<String>
    ) {
        commands.forEach { raw ->
            val command = raw.trim()
                .removePrefix("/")
                .replace("{player}", player.name)
                .replace("%player%", player.name)
                .replace("-player", player.name)

            if (command.isNotEmpty()) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)
            }
        }
    }

    private fun giveItems(
        player: Player,
        items: List<ItemStack>
    ) {
        items.forEach { stack ->
            val leftover = player.inventory.addItem(stack.clone())

            if (leftover.isNotEmpty()) {
                leftover.values.forEach { item ->
                    player.world.dropItemNaturally(player.location, item)
                }
            }
        }
    }

    private fun parseItemStack(raw: String): ItemStack? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val parts = trimmed.split(":", limit = 2)
        val materialName = parts[0].trim().uppercase()
        val material = Material.getMaterial(materialName) ?: return null
        val amount = parts.getOrNull(1)?.trim()?.toIntOrNull()?.coerceAtLeast(1) ?: 1

        return ItemStack(material, amount)
    }

    private fun resolveUser(player: Player): User? {
        return userService.get(player.uniqueId) ?: run {
            messages.send(player, "command.player_not_loaded")
            null
        }
    }

    private fun openLater(action: () -> Unit) {
        plugin.server.scheduler.runTask(plugin, Runnable { action() })
    }

    private fun ensureShopEnabled(player: Player): Boolean {
        if (settings.isShopEnabled()) {
            return true
        }

        messages.send(player, "shop.disabled")
        return false
    }

    private fun isPlayableSlot(slot: Int): Boolean {
        return slot in 0 until 45 && slot != SLOT_BALANCE
    }

    private fun colorize(text: String): String {
        return text.replace("&", "§")
    }
}
