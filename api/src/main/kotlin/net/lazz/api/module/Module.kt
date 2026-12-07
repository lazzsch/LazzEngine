package net.lazz.api.module

/**
 * Public module lifecycle contract. Implementations normally extend [AbstractModule].
 */
interface Module {
    val id: String

    fun onLoad() {}

    fun onEnable() {}

    fun onDisable() {}
}
