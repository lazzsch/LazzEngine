package net.lazz.modules.sharkautopickup.listener

import dev.rosewood.rosestacker.api.RoseStackerAPI
import dev.rosewood.rosestacker.stack.StackedItem
import net.lazz.core.Core
import net.lazz.modules.sharkautopickup.service.AutoPickupService
import org.bukkit.Location
import org.bukkit.NamespacedKey
import org.bukkit.entity.EntityType
import org.bukkit.entity.ExperienceOrb
import org.bukkit.entity.Item
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDropItemEvent
import org.bukkit.event.entity.EntitySpawnEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import java.util.HashMap
import java.util.HashSet
import java.util.LinkedList
import java.util.UUID

class AutoPickupListener(
    private val plugin: Core,
    private val service: AutoPickupService
) : Listener {

    data class BreakContext(
        val playerId: UUID,
        val location: Location,
        val time: Long
    )

    private val minerKey = NamespacedKey(plugin, "miner")
    private val breakQueue = LinkedList<BreakContext>()
    private val sellBuffer = HashMap<UUID, MutableList<ItemStack>>()
    private val sellTasks = HashSet<UUID>()
    private val contextLifetime = 1200L

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockBreak(event: BlockBreakEvent) {
        val player = event.player
        if (!service.hasPickup(player.uniqueId)) return

        breakQueue.addLast(
            BreakContext(player.uniqueId, event.block.location, System.currentTimeMillis())
        )

        val xp = event.expToDrop
        event.expToDrop = 0
        if (xp > 0) {
            player.giveExp(xp)
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onBlockDrop(event: BlockDropItemEvent) {
        val player = event.player
        if (!service.hasPickup(player.uniqueId)) return

        val iterator = event.items.iterator()

        while (iterator.hasNext()) {
            val entity = iterator.next()
            val item = entity.itemStack

            if (service.isBlacklisted(item)) {
                continue
            }

            val fixed = item.clone()
            service.debug("BLOCK DROP ${fixed.type} x${fixed.amount}")

            entity.remove()
            iterator.remove()

            bufferSell(player, fixed)
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onEntitySpawn(event: EntitySpawnEvent) {
        val entity = event.entity

        if (entity.type != EntityType.ITEM && entity.type != EntityType.EXPERIENCE_ORB) {
            return
        }

        if (entity is ExperienceOrb) {
            val player = getRecentMiner(entity.location) ?: return
            if (!service.hasPickup(player.uniqueId)) return

            player.giveExp(entity.experience)
            entity.remove()
            return
        }

        if (entity is Item) {
            if (entity.persistentDataContainer.has(minerKey, PersistentDataType.STRING)) {
                entity.remove()
                return
            }

            val player = getRecentMiner(entity.location) ?: return
            if (!service.hasPickup(player.uniqueId)) return
            if (service.isBlacklisted(entity.itemStack)) return

            plugin.server.scheduler.runTask(plugin, Runnable {
                if (!entity.isValid) return@Runnable

                val realAmount = getRealAmount(entity)
                val fixed = entity.itemStack.clone()
                fixed.amount = realAmount

                service.debug("ENTITY PICKUP ${fixed.type} x$realAmount")
                bufferSell(player, fixed)

                entity.remove()
            })
        }
    }

    private fun getRealAmount(entity: Item): Int {
        return try {
            val stacked: StackedItem? = RoseStackerAPI.getInstance().getStackedItem(entity)
            val amount = stacked?.stackSize ?: entity.itemStack.amount

            service.debug("STACK CHECK ${entity.itemStack.type} real=$amount")
            amount
        } catch (ex: Exception) {
            entity.itemStack.amount
        }
    }

    private fun bufferSell(player: Player, item: ItemStack) {
        val uuid = player.uniqueId
        val list = sellBuffer.computeIfAbsent(uuid) { mutableListOf() }
        list.add(item.clone())

        service.debug("BUFFER ADD ${item.type} x${item.amount} total=${list.sumOf { it.amount }}")

        if (sellTasks.contains(uuid)) return
        sellTasks.add(uuid)

        plugin.server.scheduler.runTaskLater(plugin, Runnable {
            sellTasks.remove(uuid)

            val items = sellBuffer.remove(uuid) ?: return@Runnable
            service.debug("BUFFER FLUSH total=${items.sumOf { it.amount }}")

            handlePickup(player, items)
        }, 3L)
    }

    private fun getRecentMiner(location: Location): Player? {
        val now = System.currentTimeMillis()
        val iterator = breakQueue.iterator()

        while (iterator.hasNext()) {
            val ctx = iterator.next()

            if (now - ctx.time > contextLifetime) {
                iterator.remove()
                continue
            }

            val player = plugin.server.getPlayer(ctx.playerId) ?: continue
            if (ctx.location.world == location.world && ctx.location.distanceSquared(location) <= 9) {
                return player
            }
        }

        return null
    }

    private fun handlePickup(player: Player, items: List<ItemStack>) {
        if (items.isEmpty()) return

        val sellHook = service.sellHook
        service.debug("HANDLE total=${items.sumOf { it.amount }}")

        if (service.hasSell(player.uniqueId) && sellHook != null) {
            val remaining = sellHook.sell(player, items)
            service.debug("SELL remaining=${remaining.sumOf { it.amount }}")

            if (remaining.isEmpty()) {
                return
            }

            remaining.forEach { item ->
                val leftover = player.inventory.addItem(item)
                if (leftover.isNotEmpty()) {
                    leftover.values.forEach {
                        player.world.dropItemNaturally(player.location, it)
                    }
                }
            }

            return
        }

        items.forEach { item ->
            val leftover = player.inventory.addItem(item)
            if (leftover.isNotEmpty()) {
                leftover.values.forEach {
                    player.world.dropItemNaturally(player.location, it)
                }
            }
        }
    }
}
