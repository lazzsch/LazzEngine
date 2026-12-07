package net.lazz.modules.voxyholograms.animation

import net.lazz.modules.voxyholograms.HologramApi
import net.lazz.modules.voxyholograms.line.LineImpl
import net.lazz.modules.voxyholograms.util.BukkitFuture
import org.bukkit.scheduler.BukkitTask
import kotlin.math.*

enum class Animations(val task: (LineImpl<*>) -> BukkitTask) {

    CIRCLE({ line ->
        val holo = line.hologram
        var yaw = 0.0
        BukkitFuture.runTaskTimerAsynchronously(2, 2) {
            holo.pvt.seeingPlayers.forEach { player ->
                HologramApi.packetImpl().rotate(player, line.entityID, yaw = yaw)
            }
            yaw += 10
        }
    }),

    BOUNCE({ line ->
        val holo = line.hologram
        val loc = holo.location
        var up = true
        var heightOffset = 0.0
        BukkitFuture.runTaskTimerAsynchronously(2, 2) {
            heightOffset += if (up) 0.05 else -0.05
            if (heightOffset >= 0.5) up = false
            if (heightOffset <= 0) up = true
            holo.pvt.seeingPlayers.forEach { player ->
                HologramApi.packetImpl().move(player, line.entityID, loc, y = heightOffset)
            }
        }
    }),

    SPIRAL({ line ->
        val holo = line.hologram
        val loc = holo.location
        var angle = 0.0
        BukkitFuture.runTaskTimerAsynchronously(2, 2) {
            val xOffset = sin(Math.toRadians(angle)) * 0.3
            val zOffset = cos(Math.toRadians(angle)) * 0.3
            holo.pvt.seeingPlayers.forEach { player ->
                HologramApi.packetImpl().move(player, line.entityID, loc, x = xOffset, z = zOffset)
            }
            angle += 10
        }
    }),

    SPIRAL_TORNADO({ line ->
        val holo = line.hologram
        val baseLoc = holo.location.clone()
        var angle = -1.0
        var height = -2.0
        var goingUp = true

        BukkitFuture.runTaskTimerAsynchronously(2, 2) {
            // Movimento circular
            val xOffset = sin(Math.toRadians(angle)) * 0.9
            val zOffset = cos(Math.toRadians(angle)) * 0.9

            // Movimento vertical ajustado
            if (goingUp) {
                height += 0.05
                if (height >= 1.5) goingUp = false
            } else {
                height -= 0.05
                if (height <= -1.0) goingUp = true
            }

            val currentLoc = baseLoc.clone().add(xOffset, height, zOffset)

            holo.pvt.seeingPlayers.forEach { player ->
                HologramApi.packetImpl().move(player, line.entityID, currentLoc)

                val yaw = (angle + 180) % 360
                HologramApi.packetImpl().rotate(player, line.entityID, yaw)
            }

            angle += 10
            if (angle >= 360) angle = 0.0
        }
    }),

    WAVE({ line ->
        val holo = line.hologram
        val loc = holo.location
        var waveOffset = 0.0
        BukkitFuture.runTaskTimerAsynchronously(2, 2) {
            waveOffset += 0.2
            val yOffset = sin(waveOffset) * 0.3
            holo.pvt.seeingPlayers.forEach { player ->
                HologramApi.packetImpl().move(player, line.entityID, loc, y = yOffset)
            }
        }
    }),

    EIGHT_LOOP({ line ->
        val holo = line.hologram
        val loc = holo.location
        var t = 0.0
        BukkitFuture.runTaskTimerAsynchronously(2, 2) {
            val xOffset = sin(t) * 0.4
            val zOffset = sin(t * 2) * 0.2
            holo.pvt.seeingPlayers.forEach { player ->
                HologramApi.packetImpl().move(player, line.entityID, loc, x = xOffset, z = zOffset)
            }
            t += 0.2
        }
    }),

    CHAOS_ORBIT({ line ->
        val holo = line.hologram
        val loc = holo.location
        var angle = 0.0
        var radius = 0.1
        BukkitFuture.runTaskTimerAsynchronously(1, 1) {
            radius = 0.1 + sin(angle / 10) * 0.4
            val xOffset = cos(angle) * radius
            val zOffset = sin(angle) * radius
            val yOffset = sin(angle / 3) * 0.2
            holo.pvt.seeingPlayers.forEach { player ->
                HologramApi.packetImpl().move(player, line.entityID, loc, x = xOffset, y = yOffset, z = zOffset)
                HologramApi.packetImpl().rotate(player, line.entityID, yaw = angle * 15)
            }
            angle += 0.1
        }
    }),

    TELEPORT_BLINK({ line ->
        val holo = line.hologram
        val loc = holo.location
        var tick = 0
        BukkitFuture.runTaskTimerAsynchronously(10, 10) {
            tick++
            val randomX = (Math.random() - 0.5) * 1.5
            val randomY = (Math.random() - 0.5) * 1.0
            val randomZ = (Math.random() - 0.5) * 1.5
            holo.pvt.seeingPlayers.forEach { player ->
                HologramApi.packetImpl().move(player, line.entityID, loc, x = randomX, y = randomY, z = randomZ)
            }
            if (tick >= 50) tick = 0
        }
    }),

    FLOATING_STAR({ line ->
        val holo = line.hologram
        val loc = holo.location
        var angle = 0.0
        BukkitFuture.runTaskTimerAsynchronously(2, 2) {
            val xOffset = cos(angle) * 0.3
            val yOffset = sin(angle * 3) * 0.2
            val zOffset = sin(angle) * 0.3
            holo.pvt.seeingPlayers.forEach { player ->
                HologramApi.packetImpl().move(player, line.entityID, loc, x = xOffset, y = yOffset, z = zOffset)
                HologramApi.packetImpl().rotate(player, line.entityID, yaw = angle * 15)
            }
            angle += 0.1
        }
    }),

    POSSESSED_ROTATION({ line ->
        val holo = line.hologram
        var yaw = 0.0
        BukkitFuture.runTaskTimerAsynchronously(1, 1) {
            val loc = holo.location.clone().add(0.0, 0.3, 0.0)
            yaw += 30
            holo.pvt.seeingPlayers.forEach { player ->
                HologramApi.packetImpl().rotate(player, line.entityID, yaw = yaw)
                //HologramApi.packetImpl().spawnParticle(player, Particle.SMOKE_NORMAL, loc.x, loc.y, loc.z, count = 2, offsetX = 0.05, offsetY = 0.01, offsetZ = 0.05, speed = 0.01)
                //HologramApi.packetImpl().spawnParticle(player, Particle.REDSTONE, loc.x, loc.y - 0.1, loc.z)
            }
        }
    }),

    DARK_PORTAL_SPIRAL({ line ->
        val holo = line.hologram
        val loc = holo.location
        var angle = 0.0
        BukkitFuture.runTaskTimerAsynchronously(1, 1) {
            val radius = 0.4
            val xOffset = cos(angle) * radius
            val zOffset = sin(angle) * radius
            val yOffset = sin(angle * 3) * 0.15
            val x = loc.x + xOffset
            val y = loc.y + yOffset
            val z = loc.z + zOffset
            holo.pvt.seeingPlayers.forEach { player ->
                HologramApi.packetImpl().move(player, line.entityID, loc, x = xOffset, y = yOffset, z = zOffset)
                //HologramApi.packetImpl().spawnParticle(player, Particle.PORTAL, x, y, z, count = 5, offsetX = 0.01, offsetY = 0.01, offsetZ = 0.01, speed = 0.02)
            }
            angle += 0.1
        }
    }),

    VOID_RISE({ line ->
        val holo = line.hologram
        val loc = holo.location
        var pulse = 0.0
        BukkitFuture.runTaskTimerAsynchronously(1, 1) {
            val yOffset = sin(pulse) * 0.15
            val y = loc.y + yOffset
            holo.pvt.seeingPlayers.forEach { player ->
                HologramApi.packetImpl().move(player, line.entityID, loc, y = yOffset)
                //HologramApi.packetImpl().spawnParticle(player, Particle.CLOUD, loc.x, y, loc.z, count = 2, offsetX = 0.05, offsetY = 0.01, offsetZ = 0.05, speed = 0.01)
                //HologramApi.packetImpl().spawnParticle(player, Particle.SPELL_WITCH, loc.x, y, loc.z, count = 1, offsetX = 0.01, offsetY = 0.01, offsetZ = 0.01, speed = 0.01)
            }
            pulse += 0.2
        }
    }),

    RITUAL_SUMMON({ line ->
        val holo = line.hologram
        val baseLoc = holo.location
        var tick = 0.0
        BukkitFuture.runTaskTimerAsynchronously(1, 1) {
            tick += 0.15
            val yOffset = sin(tick) * 0.3
            val radius = 0.4
            val points = 6
            val angleStep = (2 * Math.PI) / points
            holo.pvt.seeingPlayers.forEach { player ->
                for (i in 0 until points) {
                    val angle = angleStep * i + tick
                    val x = baseLoc.x + cos(angle) * radius
                    val z = baseLoc.z + sin(angle) * radius
                    val y = baseLoc.y + 0.05
                    //HologramApi.packetImpl().spawnParticle(player, Particle.REDSTONE, x, y, z, count = 0, speed = 1.0)
                }
                HologramApi.packetImpl().move(player, line.entityID, baseLoc, y = yOffset)
            }
        }
    })
}
