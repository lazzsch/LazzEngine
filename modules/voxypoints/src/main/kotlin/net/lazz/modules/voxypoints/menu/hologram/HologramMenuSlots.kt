package net.lazz.modules.voxypoints.menu.hologram

import net.lazz.modules.voxypoints.menu.VoxyPointsMenuStyle

object HologramMenuSlots {

    private val contentSlotList = listOf(
        10, 11, 12, 13, 14, 15, 16,
        19, 20, 21, 22, 23, 24, 25,
        28, 29, 30, 31, 32, 33, 34
    )

    private val languageSlotList = listOf(
        10, 11, 12, 13, 14, 15, 16,
        19, 20, 21, 22, 23, 24, 25,
        28, 29, 30, 31, 32, 33, 34,
        37, 38, 39, 40, 41, 42, 43
    )

    fun animationSlots(): List<Int> {
        return contentSlotList
    }

    fun lineSlots(): List<Int> {
        return contentSlotList
    }

    fun contentSlots(): List<Int> {
        return contentSlotList
    }

    fun languageSlots(): List<Int> {
        return languageSlotList
    }

    fun footerSlots(rows: Int = 6): Set<Int> {
        return VoxyPointsMenuStyle.footerSlots(rows)
    }
}
