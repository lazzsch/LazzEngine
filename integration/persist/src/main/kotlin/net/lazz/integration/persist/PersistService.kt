package net.lazz.integration.persist

import net.lazz.core.Core
import java.sql.Connection
import java.sql.Driver
import java.util.Properties

class PersistService(private val plugin: Core) {

    private var connection: Connection? = null

    fun open() {
        val directory = java.io.File(plugin.dataFolder, "module-data/lazzpersist")
        directory.mkdirs()
        val url = "jdbc:h2:file:${directory.absolutePath.replace('\\', '/')}/transactions"

        val driverClass = Class.forName("org.h2.Driver", true, javaClass.classLoader)
        val driver = driverClass.getDeclaredConstructor().newInstance() as Driver
        val properties = Properties().apply { setProperty("user", "sa") }

        connection = driver.connect(url, properties).also { connection ->
            connection.autoCommit = true
            connection.createStatement().use { statement ->
                statement.execute(
                    "CREATE TABLE IF NOT EXISTS tx (" +
                        "id VARCHAR(128) PRIMARY KEY, " +
                        "amount INT NOT NULL, " +
                        "created_at BIGINT NOT NULL)"
                )
            }
        }
    }

    fun isOpen(): Boolean = connection?.isClosed == false

    fun record(id: String, amount: Int) {
        val connection = connection ?: error("database is closed")
        connection.autoCommit = false
        try {
            connection.prepareStatement(
                "MERGE INTO tx (id, amount, created_at) KEY(id) VALUES (?, ?, ?)"
            ).use { statement ->
                statement.setString(1, id)
                statement.setInt(2, amount)
                statement.setLong(3, System.currentTimeMillis())
                statement.executeUpdate()
            }
            connection.commit()
        } catch (ex: Exception) {
            connection.rollback()
            throw ex
        } finally {
            connection.autoCommit = true
        }
    }

    fun failingTransaction(id: String, amount: Int) {
        val connection = connection ?: error("database is closed")
        connection.autoCommit = false
        try {
            connection.prepareStatement(
                "INSERT INTO tx (id, amount, created_at) VALUES (?, ?, ?)"
            ).use { statement ->
                statement.setString(1, id)
                statement.setInt(2, amount)
                statement.setLong(3, System.currentTimeMillis())
                statement.executeUpdate()
            }
            throw IllegalStateException("INTENTIONAL transaction failure")
        } catch (ex: Exception) {
            connection.rollback()
            throw ex
        } finally {
            connection.autoCommit = true
        }
    }

    fun count(): Int = scalar("SELECT COUNT(*) FROM tx")

    fun sum(): Int = scalar("SELECT COALESCE(SUM(amount), 0) FROM tx")

    private fun scalar(sql: String): Int {
        val connection = connection ?: return 0
        connection.createStatement().use { statement ->
            statement.executeQuery(sql).use { result ->
                return if (result.next()) result.getInt(1) else 0
            }
        }
    }

    fun close() {
        val connection = connection ?: return
        this.connection = null
        runCatching {
            if (!connection.autoCommit) connection.rollback()
            connection.close()
        }
        plugin.logger.info("[Persistence] module-owned connection closed")
    }
}
