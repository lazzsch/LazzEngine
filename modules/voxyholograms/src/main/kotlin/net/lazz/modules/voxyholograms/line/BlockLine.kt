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

open class BlockLine(
    hologram: Hologram,
    block: MutableState<ItemStack>,
    private val clickable: Boolean = false,
    val small: Boolean = false,
    val text: String? = null
) : LineImpl<ItemStack>(hologram, EntityType.ARMOR_STAND) {

    private val _mutableStateOf = block
    private var firstRender = true
    var hitbox: AABB? = null
        protected set

    var onClick: Consumer<Player>? = null

    private fun parse(player: Player): String {
        firstRender = false
        return text?.let { replacePlaceholdersAndColors(player, it) } ?: ""
    }

    private fun replacePlaceholdersAndColors(player: Player, input: String): String {
        val colored = ChatColor.translateAlternateColorCodes('&', input)
        return HologramApi.manager().renderText(player, colored)
    }

    override var value: ItemStack
        get() = _mutableStateOf.get()
        set(value) = _mutableStateOf.set(value)

    override val type: Type = Type.BLOCK_LINE

    override fun isClickable(): Boolean = clickable

    override fun show(player: Player) {
        spawn(player)

        val parsed = text?.takeIf { it.isNotBlank() }?.let { parse(player) }

        HologramApi.packetImpl().metadataText(
            player,
            entityID,
            nameTag = parsed,
            invisible = true
        )
        HologramApi.packetImpl().metadataArmorStandFlags(player, entityID, small = small)

        this.update(player)

        if (firstRender) {
            firstRender = false
            _mutableStateOf.addObserver(this)
        }
    }

    override fun hide(player: Player) {
        destroy(player)
    }

    override fun update(player: Player) {
        val parsed = text?.takeIf { it.isNotBlank() }?.let { parse(player) }
        HologramApi.packetImpl().metadataText(player, entityID, nameTag = parsed)
        HologramApi.packetImpl().metadataArmorStandFlags(player, entityID, small = small)
        HologramApi.packetImpl().equip(player, entityID, helmet = value)
    }

    override fun update(newValue: ItemStack) {
        this.value = newValue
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
