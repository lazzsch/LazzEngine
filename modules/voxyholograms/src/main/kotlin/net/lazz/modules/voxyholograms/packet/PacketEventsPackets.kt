package net.lazz.modules.voxyholograms.packet

import com.github.retrooper.packetevents.event.PacketListener
import com.github.retrooper.packetevents.event.PacketReceiveEvent
import com.github.retrooper.packetevents.protocol.entity.data.EntityData
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes
import com.github.retrooper.packetevents.protocol.packettype.PacketType
import com.github.retrooper.packetevents.protocol.player.Equipment
import com.github.retrooper.packetevents.protocol.player.EquipmentSlot
import com.github.retrooper.packetevents.protocol.player.User
import com.github.retrooper.packetevents.util.Vector3d
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRotation
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityVelocity
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity
import io.github.retrooper.packetevents.adventure.serializer.legacy.LegacyComponentSerializer
import io.github.retrooper.packetevents.util.SpigotConversionUtil
import net.lazz.modules.voxyholograms.HologramApi
import net.lazz.modules.voxyholograms.line.TextLine
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.EntityType
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.metadata.FixedMetadataValue
import java.util.Optional
import java.util.UUID
import kotlin.math.absoluteValue

class PacketEventsPackets : IPacket, PacketListener {

    override fun deletePacket(player: Player, entityId: Int) {
        WrapperPlayServerDestroyEntities(entityId).send(player)
    }

    override fun equip(player: Player, entityId: Int, helmet: ItemStack) {
        val packet = WrapperPlayServerEntityEquipment(
            entityId,
            listOf(
                Equipment(
                    EquipmentSlot.HELMET,
                    SpigotConversionUtil.fromBukkitItemStack(helmet)
                )
            )
        )
        packet.send(player)
    }

    override fun metadataItem(player: Player, entityId: Int, item: ItemStack) {
        val entityData = mutableListOf<EntityData<*>>()
        entityData.add(EntityData<Boolean>(5, EntityDataTypes.BOOLEAN, true))
        entityData.add(
            EntityData<com.github.retrooper.packetevents.protocol.item.ItemStack>(
                8,
                EntityDataTypes.ITEMSTACK,
                SpigotConversionUtil.fromBukkitItemStack(item)
            )
        )

        WrapperPlayServerEntityMetadata(entityId, entityData).send(player)
    }

    private val cooldownKey = "voxyholograms_click_cooldown"

    override fun onPacketReceive(event: PacketReceiveEvent) {
        if (event.packetType != PacketType.Play.Client.INTERACT_ENTITY) return

        val wrapper = WrapperPlayClientInteractEntity(event)
        val entityId = wrapper.entityId
        val user: User = event.user
        val player = Bukkit.getPlayer(user.uuid) ?: return

        val line = HologramApi.manager().findLineByEntityId(entityId) ?: return
        if (line.entityID != entityId || !line.isClickable()) return

        val currentTime = System.currentTimeMillis()
        val meta = player.getMetadata(cooldownKey).firstOrNull()?.asLong() ?: 0

        if (currentTime - meta < 1000) return

        player.setMetadata(cooldownKey, FixedMetadataValue(HologramApi.plugin(), currentTime))

        event.isCancelled = true

        Bukkit.getScheduler().runTask(HologramApi.plugin(), Runnable {
            runCatching { line.handleClick(player) }
                .onFailure { ex ->
                    HologramApi.plugin().logger.warning(
                        "[VoxyHolograms] Click handler failed for entity $entityId: ${ex.message}"
                    )
                }
        })
    }

    override fun metadataText(player: Player, entityId: Int, nameTag: String?, invisible: Boolean) {
        val entityData = mutableListOf<EntityData<*>>()

        if (invisible) entityData.add(EntityData<Byte>(0, EntityDataTypes.BYTE, 0x20.toByte()))
        if (nameTag != null) {
            entityData.add(
                EntityData<Optional<net.kyori.adventure.text.Component>>(
                    2,
                    EntityDataTypes.OPTIONAL_ADV_COMPONENT,
                    Optional.of(LegacyComponentSerializer.legacyAmpersand().deserialize(nameTag))
                )
            )
            entityData.add(EntityData<Boolean>(3, EntityDataTypes.BOOLEAN, true))
        }

        WrapperPlayServerEntityMetadata(entityId, entityData).send(player)
    }

    override fun metadataArmorStandFlags(
        player: Player,
        entityId: Int,
        small: Boolean,
        arms: Boolean,
        noBasePlate: Boolean,
        marker: Boolean
    ) {
        var flags = 0
        if (small) flags = flags or 0x01
        if (arms) flags = flags or 0x04
        if (noBasePlate) flags = flags or 0x08
        if (marker) flags = flags or 0x10

        if (flags == 0) return

        WrapperPlayServerEntityMetadata(
            entityId,
            listOf(
                // ArmorStand flags sit at index 15 in the current protocol tables.
                EntityData<Byte>(15, EntityDataTypes.BYTE, flags.toByte())
            )
        ).send(player)
    }

    override fun spawn(player: Player, entityId: Int, entityType: EntityType, location: Location) {
        WrapperPlayServerSpawnEntity(
            entityId,
            UUID.randomUUID(),
            SpigotConversionUtil.fromBukkitEntityType(entityType),
            SpigotConversionUtil.fromBukkitLocation(location),
            location.yaw,
            0,
            null
        ).send(player)
    }

    override fun teleport(player: Player, entityId: Int, location: Location) {
        WrapperPlayServerEntityTeleport(
            entityId,
            SpigotConversionUtil.fromBukkitLocation(location),
            false
        ).send(player)
    }

    override fun velocity(player: Player, entityId: Int, x: Double, y: Double, z: Double) {
        WrapperPlayServerEntityVelocity(entityId, Vector3d(x, y, z)).send(player)
    }

    override fun rotate(player: Player, entityId: Int, yaw: Double) {
        WrapperPlayServerEntityRotation(entityId, yaw.toFloat(), 0f, false).send(player)
    }

    override fun move(player: Player, entityId: Int, currentLocation: Location, x: Double, y: Double, z: Double) {
        val newLocation = currentLocation.clone().add(x, y, z)

        if (x.absoluteValue > 8 || y.absoluteValue > 8 || z.absoluteValue > 8) {
            teleport(player, entityId, newLocation)
        } else {
            WrapperPlayServerEntityTeleport(
                entityId,
                SpigotConversionUtil.fromBukkitLocation(newLocation),
                false
            ).send(player)
        }
    }
}
