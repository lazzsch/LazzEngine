package net.lazz.core.services.database.driver

interface DatabaseDriver {

    fun connect()

    fun disconnect()

    fun isConnected(): Boolean

    fun getCollection(name: String): Any
}