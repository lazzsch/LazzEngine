package net.lazz.modules.voxyholograms.packet

import org.bukkit.Location
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

interface IPacket {

    fun deletePacket(player: Player, entityId: Int)

    fun equip(player: Player, entityId: Int, helmet: ItemStack)

    fun metadataItem(player: Player, entityId: Int, item: ItemStack)

    fun metadataText(player: Player, entityId: Int, nameTag: String?, invisible: Boolean = true)

    fun metadataArmorStandFlags(
        player: Player,
        entityId: Int,
        small: Boolean = false,
        arms: Boolean = false,
        noBasePlate: Boolean = false,
        marker: Boolean = false
    )

    fun rotate(player: Player, entityId: Int, yaw: Double)

    fun spawn(player: Player, entityId: Int, entityType: EntityType, location: Location)

    fun teleport(player: Player, entityId: Int, location: Location)

    fun velocity(player: Player, entityId: Int, x: Double, y: Double, z: Double)

    fun move(player: Player, entityId: Int, currentLocation: Location, x: Double = 0.0, y: Double = 0.0, z: Double = 0.0)
}
