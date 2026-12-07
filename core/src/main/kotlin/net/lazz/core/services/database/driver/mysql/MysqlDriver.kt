package net.lazz.core.services.database.driver.mysql

import net.lazz.core.services.database.driver.DatabaseDriver
import net.lazz.core.services.user.repository.adapter.mysql.MysqlCollectionAdapter
import java.sql.Connection
import java.sql.DriverManager

class MySQLDriver(
    private val url: String,
    private val user: String,
    private val password: String
) : DatabaseDriver {

    private var connection: Connection? = null

    override fun connect() {
        connection = DriverManager.getConnection(url, user, password)
    }

    override fun disconnect() {
        connection?.close()
    }

    override fun isConnected(): Boolean {
        return connection != null && !connection!!.isClosed
    }

    override fun getCollection(name: String): Any {
        return MysqlCollectionAdapter(connection!!, name)
    }
}