package net.lazz.modules.voxyholograms.hologram

import net.lazz.modules.voxyholograms.animation.Animations
import net.lazz.modules.voxyholograms.line.BlockLine
import net.lazz.modules.voxyholograms.line.ItemLine
import net.lazz.modules.voxyholograms.line.Line
import net.lazz.modules.voxyholograms.line.LineImpl
import net.lazz.modules.voxyholograms.line.TextLine
import net.lazz.modules.voxyholograms.reactive.MutableState
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.function.Consumer

open class Hologram(
    var location: Location,
    var spawnDistance: Double = 10.0,
    var despawnDistance: Double = 10.0
) {

    val pvt = PrivateConfig(this)
    private val stateVars = mutableListOf<MutableState<*>>()
    private val lineBuilders = mutableListOf<() -> Line<*>>()
    val lines: MutableList<Line<*>> = CopyOnWriteArrayList()
    val id: UUID = UUID.randomUUID()
    private var loaded = false

    fun text(
        text: String,
        clickable: Boolean = false,
        spacing: Double = 0.0,
        onClick: ((Player) -> Unit)? = null
    ): Hologram {
        lineBuilders.add {
            val line = if (clickable && onClick != null) {
                TextLine(this, text, clickable = true).apply {
                    this.onClick = Consumer { p -> onClick.invoke(p) }
                }
            } else {
                TextLine(this, text)
            }

            line.spacing = spacing
            lines.add(line)
            line
        }
        return this
    }

    fun item(
        item: ItemStack,
        clickable: Boolean = false,
        animation: Animations? = null,
        spacing: Double = 0.0,
        onClick: ((Player) -> Unit)? = null
    ): Hologram {
        lineBuilders.add {
            val line = if (clickable && onClick != null) {
                ItemLine(this, MutableState(item), clickable = true).apply {
                    this.onClick = Consumer { p -> onClick.invoke(p) }
                }
            } else {
                ItemLine(this, item)
            }

            line.spacing = spacing
            animation?.let { line.setAnimation(it) }
            lines.add(line)
            line
        }
        return this
    }

    fun block(
        item: ItemStack,
        clickable: Boolean = false,
        small: Boolean = false,
        text: String? = null,
        animation: Animations? = null,
        spacing: Double = 0.0,
        onClick: ((Player) -> Unit)? = null
    ): Hologram {
        lineBuilders.add {
            val line = if (clickable && onClick != null) {
                BlockLine(this, MutableState(item), clickable = true, small = small, text = text).apply {
                    this.onClick = Consumer { p -> onClick.invoke(p) }
                }
            } else {
                BlockLine(this, MutableState(item), clickable = false, small = small, text = text)
            }

            line.spacing = spacing
            animation?.let { line.setAnimation(it) }
            lines.add(line)
            line
        }
        return this
    }

    fun build(): Hologram {
        lineBuilders.forEach { it.invoke() }
        lineBuilders.clear()
        return this
    }

    fun setVisibilityDistances(spawnDistance: Double, despawnDistance: Double) {
        this.spawnDistance = spawnDistance.coerceAtLeast(0.0)
        this.despawnDistance = despawnDistance.coerceAtLeast(this.spawnDistance)
    }

    fun teleport(to: Location) {
        this.location = to.clone()
        loader().teleport(this)
    }

    open fun loader(): HologramLoader = HologramLoader.TEXT_BLOCK_STANDARD

    fun show(player: Player) {
        if (!loaded) {
            pvt.load()
            loaded = true
        }

        pvt.seeingPlayers.add(player)

        for (line in lines) {
            (line as LineImpl<*>).show(player)
        }
    }

    fun hide(player: Player) {
        for (line in lines) {
            (line as LineImpl<*>).hide(player)
        }
        pvt.seeingPlayers.remove(player)
    }

    fun isShownFor(player: Player): Boolean {
        return pvt.seeingPlayers.contains(player)
    }

    fun update(player: Player) {
        lines.forEach { (it as LineImpl<*>).update(player) }
    }

    fun getLine(index: Int): Line<*>? = lines.getOrNull(index)

    fun updateTextLine(index: Int, newText: String) {
        (lines.getOrNull(index) as? TextLine)?.value = newText
    }

    fun updateItemLine(index: Int, newItem: ItemStack) {
        (lines.getOrNull(index) as? ItemLine)?.value = newItem
    }

    fun updateBlockLine(index: Int, newItem: ItemStack) {
        (lines.getOrNull(index) as? BlockLine)?.value = newItem
    }

    fun serialize(): Map<String, Any> = mapOf(
        "location" to location,
        "spawnDistance" to spawnDistance,
        "despawnDistance" to despawnDistance,
        "lines" to lines.map { mapOf("type" to it.type.name, "value" to it.value) },
        "stateVars" to stateVars.map { it.get() }
    )
}