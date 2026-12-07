package net.lazz.modules.voxyholograms.line

import net.lazz.modules.voxyholograms.HologramApi
import net.lazz.modules.voxyholograms.hologram.Hologram
import net.lazz.modules.voxyholograms.reactive.MutableState
import net.lazz.modules.voxyholograms.util.AABB
import org.bukkit.ChatColor
import org.bukkit.Location
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.function.Consumer

open class FlexibleLine(
    hologram: Hologram,
    private val contentType: ContentType,
    private val contentState: MutableState<Any>,
    private val clickable: Boolean = false,
    val small: Boolean = false
) : LineImpl<Any>(hologram, EntityType.ARMOR_STAND) {

    private var firstRender = true
    var hitbox: AABB? = null
        protected set

    var onClick: Consumer<Player>? = null

    private fun parse(player: Player): String {
        firstRender = false
        val rawText = contentState.get() as? String ?: return ""
        return replacePlaceholdersAndColors(player, rawText)
    }

    private fun replacePlaceholdersAndColors(player: Player, input: String): String {
        val colored = ChatColor.translateAlternateColorCodes('&', input)
        return HologramApi.manager().renderText(player, colored)
    }

    override var value: Any
        get() = contentState.get()
        set(value) = contentState.set(value)

    override val type: Type = when (contentType) {
        ContentType.TEXT -> Type.TEXT_LINE
        ContentType.ITEM -> Type.ITEM_LINE
        ContentType.BLOCK -> Type.BLOCK_LINE
    }

    override fun isClickable(): Boolean = clickable

    override fun show(player: Player) {
        spawn(player)

        when (contentType) {
            ContentType.TEXT -> {
                val parsed = parse(player)
                HologramApi.packetImpl().metadataText(
                    player,
                    entityID,
                    nameTag = parsed,
                    invisible = true
                )
                HologramApi.packetImpl().metadataArmorStandFlags(player, entityID, small = small)
            }
            ContentType.BLOCK -> {
                HologramApi.packetImpl().metadataText(
                    player,
                    entityID,
                    nameTag = null,
                    invisible = true
                )
                HologramApi.packetImpl().metadataArmorStandFlags(player, entityID, small = small)
            }
            ContentType.ITEM -> Unit
        }

        update(player)

        if (firstRender) {
            firstRender = false
            contentState.addObserver(this)
        }
    }

    override fun hide(player: Player) {
        destroy(player)
    }

    override fun update(player: Player) {
        when (contentType) {
            ContentType.TEXT -> {
                val parsed = parse(player)
                HologramApi.packetImpl().metadataText(
                    player,
                    entityID,
                    nameTag = parsed,
                    invisible = true
                )
                HologramApi.packetImpl().metadataArmorStandFlags(player, entityID, small = small)
            }
            ContentType.ITEM -> {
                val item = value as? ItemStack ?: return
                HologramApi.packetImpl().metadataItem(player, entityID, item = item)
            }
            ContentType.BLOCK -> {
                val item = value as? ItemStack ?: return
                HologramApi.packetImpl().metadataArmorStandFlags(player, entityID, small = small)
                HologramApi.packetImpl().equip(player, entityID, helmet = item)
            }
        }
    }

    override fun update(newValue: Any) {
        value = newValue
        observerUpdate()
    }

    override fun setCurrentLocation(value: Location) {
        super.setCurrentLocation(value)

        if (isClickable()) {
            val location = currentLocation() ?: value
            hitbox = AABB(
                AABB.Vec3D(-0.25, -0.25, -0.25),
                AABB.Vec3D(0.25, 0.25, 0.25)
            ).also {
                it.translate(AABB.Vec3D.fromLocation(location.clone().add(0.0, 2.0, 0.0)))
            }
        }
    }

    override fun handleClick(player: Player) {
        if (isClickable()) {
            onClick?.accept(player)
        }
    }
}
