package net.lazz.modules.voxyholograms.line

import net.lazz.modules.voxyholograms.HologramApi
import net.lazz.modules.voxyholograms.hologram.Hologram
import net.lazz.modules.voxyholograms.reactive.MutableState
import net.lazz.modules.voxyholograms.util.AABB
import org.bukkit.Location
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.util.function.Consumer

class ItemLine(
    hologram: Hologram,
    item: MutableState<ItemStack>,
    private val clickable: Boolean = false
) : LineImpl<ItemStack>(hologram, EntityType.ITEM) {

    constructor(hologram: Hologram, obj: ItemStack) : this(hologram, MutableState(obj))

    private val _mutableStateOf = item
    private var firstRender = true
    var hitbox: AABB? = null
        protected set

    var onClick: Consumer<Player>? = null

    override var value: ItemStack
        get() = _mutableStateOf.get()
        set(value) = _mutableStateOf.set(value)

    override val type: Type = Type.ITEM_LINE

    override fun isClickable(): Boolean = clickable

    override fun show(player: Player) {
        spawn(player)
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
        HologramApi.packetImpl().metadataItem(player, entityID, item = value)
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
