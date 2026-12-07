package net.lazz.modules.voxyholograms.line

import org.bukkit.Location
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.scheduler.BukkitTask
import net.lazz.modules.voxyholograms.HologramApi
import net.lazz.modules.voxyholograms.animation.Animations
import net.lazz.modules.voxyholograms.hologram.Hologram
import net.lazz.modules.voxyholograms.reactive.Observer
import org.jetbrains.annotations.ApiStatus
import java.util.*
import java.util.concurrent.atomic.AtomicInteger

sealed class LineImpl<T>(
    val hologram: Hologram,
    private val entityType: EntityType
) : Observer, Line<T> {

    private var location: Location? = null
    var spacing: Double = 0.0

    // Exposed Methods
    abstract override val type: Type
    override val entityID: Int = IDs_COUNTER.getAndIncrement()

    // abstract internal
    abstract override var value: T

    override fun currentLocation() = location

    abstract override fun update(newValue: T)

    private val animationTasks = mutableListOf<BukkitTask>()

    override fun setAnimation(animation: Animations) {
        // Substitui todas as animaÃ§Ãµes existentes por uma nova
        cancelAnimations()
        addAnimation(animation)
    }

    private fun addAnimation(animation: Animations) {
        val task = animation.task(this)
        animationTasks.add(task)
    }

    override fun cancelAnimation() {
        cancelAnimations()
    }

    fun cancelAnimations() {
        animationTasks.forEach { it.cancel() }
        animationTasks.clear()
    }

    // Internal

    abstract fun show(player: Player)
    abstract fun hide(player: Player)
    abstract fun update(player: Player)

    fun destroy(player: Player) {
        HologramApi.packetImpl().deletePacket(player, entityID)
    }

    fun spawn(player: Player): Boolean {
        HologramApi.packetImpl().spawn(player, entityID, entityType, location ?: return false)
        return true
    }

    fun teleport(player: Player): Boolean {
        HologramApi.packetImpl().teleport(player, entityID, location ?: return false)
        return true
    }

    open fun setCurrentLocation(value: Location) {
        this.location = value.clone().add(0.0, spacing, 0.0)
    }

    override fun observerUpdate() {
        for (player in hologram.pvt.seeingPlayers) {
            update(player)
        }
    }

    companion object {
        val IDs_COUNTER = AtomicInteger(500 + Random().nextInt())
    }

    enum class Type {
        EXTERNAL,
        TEXT_LINE,

        @ApiStatus.Experimental
        CLICKABLE_TEXT_LINE,

        ITEM_LINE,

        @ApiStatus.Experimental
        BLOCK_LINE
    }
}
