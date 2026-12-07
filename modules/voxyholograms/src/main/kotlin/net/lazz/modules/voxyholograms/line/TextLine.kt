package net.lazz.modules.voxyholograms.line

import net.lazz.modules.voxyholograms.HologramApi
import net.lazz.modules.voxyholograms.hologram.Hologram
import net.lazz.modules.voxyholograms.reactive.MutableState
import net.lazz.modules.voxyholograms.util.AABB
import org.bukkit.Location
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import java.util.function.Consumer

open class TextLine(
    hologram: Hologram,
    text: String,
    private val args: Array<*>? = null,
    private val clickable: Boolean = false
) : LineImpl<String>(hologram, EntityType.ARMOR_STAND) {

    override var value: String = if (args == null) text else text.replace("{}", "%s")
    private var firstRender = true
    private var isEmpty = false
    var hitbox: AABB? = null
        protected set

    var onClick: Consumer<Player>? = null

    private fun parse(player: Player): String {
        val resolvedArgs = args?.mapIndexed { _, arg ->
            when (arg) {
                is MutableState<*> -> {
                    if (firstRender) arg.addObserver(this)
                    arg.get()
                }
                else -> arg
            }
        }?.toTypedArray()

        firstRender = false

        val formattedText = if (resolvedArgs != null) {
            String.format(value, *resolvedArgs)
        } else {
            value
        }

        return HologramApi.manager().renderText(player, formattedText)
    }

    override val type: Type = Type.TEXT_LINE

    override fun setCurrentLocation(value: Location) {
        super.setCurrentLocation(value)

        if (clickable) {
            val halfWidth = 0.105 * (this.value.length / 2.0)
            val location = currentLocation() ?: value
            hitbox = AABB(
                AABB.Vec3D(-halfWidth, -0.040, -halfWidth),
                AABB.Vec3D(halfWidth, +0.040, halfWidth)
            ).apply {
                translate(AABB.Vec3D.fromLocation(location.clone().add(0.0, 2.35, 0.0)))
            }
        }
    }

    override fun show(player: Player) {
        isEmpty = value.isEmpty()
        if (!isEmpty) {
            spawn(player)
            HologramApi.packetImpl().metadataText(player, entityID, nameTag = parse(player))
        }
    }

    override fun hide(player: Player) {
        destroy(player)
    }

    override fun update(player: Player) {
        val valueEmpty = value.isEmpty()

        when {
            isEmpty && valueEmpty -> return
            !isEmpty && valueEmpty -> {
                destroy(player)
                isEmpty = true
            }
            isEmpty && !valueEmpty -> {
                spawn(player)
                isEmpty = false
                HologramApi.packetImpl().metadataText(player, entityID, nameTag = parse(player))
            }
            else -> {
                HologramApi.packetImpl().metadataText(player, entityID, nameTag = parse(player), invisible = true)
            }
        }
    }

    override fun update(newValue: String) {
        this.value = newValue
        observerUpdate()
    }

    override fun isClickable(): Boolean = clickable

    override fun handleClick(player: Player) {
        if (clickable) onClick?.accept(player)
    }
}
