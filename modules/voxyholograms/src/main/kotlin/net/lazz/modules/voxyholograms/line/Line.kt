package net.lazz.modules.voxyholograms.line

import org.bukkit.Location
import net.lazz.modules.voxyholograms.animation.Animations
import org.bukkit.entity.Player

interface Line<T> {

    val type : LineImpl.Type

    val entityID : Int

    val value: T

    fun currentLocation(): Location?

    fun update(newValue: T)

    fun setAnimation(animation: Animations)

    fun cancelAnimation()

    fun isClickable(): Boolean

    fun handleClick(player: Player)
}
