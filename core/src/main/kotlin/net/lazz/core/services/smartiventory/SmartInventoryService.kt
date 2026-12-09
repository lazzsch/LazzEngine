package net.lazz.core.services.smartiventory

import net.lazz.core.Core
import net.lazz.core.annotation.OnEnable
import net.lazz.core.annotation.Service
import net.lazz.core.services.log.ServiceLogger
import net.lazz.core.services.smartiventory.holder.SmartInventoryHolder
import org.bukkit.Bukkit
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.player.PlayerQuitEvent
import java.util.UUID

@Service
class SmartInventoryService(private val plugin: Core) : Listener, net.lazz.api.service.SmartInventoryServiceApi {
    private val sessions = mutableMapOf<Pair<String, UUID>, SmartInventorySessionImpl>()

    override fun create(
        ownerId: String,
        holderName: String,
        title: String,
        player: org.bukkit.entity.Player,
        items: List<org.bukkit.inventory.ItemStack>,
        paginated: Boolean,
        rows: Int,
        syncChannels: Set<String>
    ): net.lazz.api.service.SmartInventoryApi {
        val inventory = SmartInventory(
            holderName = "$ownerId:$holderName",
            title = title,
            items = items,
            player = player,
            isPaginated = paginated,
            rows = rows,
            syncMode = if (syncChannels.isEmpty()) SmartInventory.SyncMode.PRIVATE else SmartInventory.SyncMode.SYNCED,
            syncChannels = syncChannels
        )
        val handle = net.lazz.core.api.ApiSmartInventoryAdapter(plugin, inventory)
        val sessionKey = ownerId.lowercase() to player.uniqueId
        val session = sessions.getOrPut(sessionKey) {
            SmartInventorySessionImpl(player, ownerId) { ended ->
                sessions.remove(sessionKey, ended)
            }
        }
        session.register(inventory)
        handle.session = session
        val moduleManager = plugin.services.get<net.lazz.core.services.module.ModuleService>()
        val context = moduleManager.moduleContexts[ownerId.lowercase()]
            ?: throw IllegalStateException("Cannot create SmartInventory for inactive module '$ownerId'")
        context.trackResource("smart-inventory-${java.util.UUID.randomUUID()}", handle)
        return handle
    }

    val logger = ServiceLogger(plugin.logService, "SmartInventoryService")

    @OnEnable
    fun onEnable() {
        Bukkit.getPluginManager().registerEvents(this, plugin)
        logger.debug("Registered listener")
    }

    @EventHandler(priority = EventPriority.LOW)
    fun handleClick(event: InventoryClickEvent) {
        val holder = event.view.topInventory.holder as? SmartInventoryHolder ?: return
        holder.inventoryHandler.handleClick(event)
    }

    @EventHandler(priority = EventPriority.LOW)
    fun handleClose(event: InventoryCloseEvent) {
        val holder = event.inventory.holder as? SmartInventoryHolder ?: return
        holder.inventoryHandler.handleClose()
    }

    @EventHandler(priority = EventPriority.LOW)
    fun handleDrag(event: InventoryDragEvent) {
        val holder = event.view.topInventory.holder as? SmartInventoryHolder ?: return
        holder.inventoryHandler.handleDrag(event)
    }

    @EventHandler
    fun handleQuit(event: PlayerQuitEvent) {
        sessions.filterKeys { it.second == event.player.uniqueId }.values.toList().forEach(SmartInventorySessionImpl::closeForQuit)
    }
}
