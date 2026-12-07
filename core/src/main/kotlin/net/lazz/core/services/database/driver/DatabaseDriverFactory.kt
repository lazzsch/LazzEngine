package net.lazz.core.services.database.driver

import net.lazz.core.Core
import net.lazz.core.services.database.DatabaseService
import net.lazz.core.services.database.config.*
import net.lazz.core.services.database.driver.mongo.*
import net.lazz.core.services.database.driver.mysql.*
import net.lazz.core.services.database.driver.file.*
import net.lazz.core.services.database.driver.memory.*
import net.lazz.core.services.database.driver.mongo.connect.MongoConnection
import net.lazz.core.services.task.TaskService

object DatabaseDriverFactory {

    fun create(
        core: Core,
        service: DatabaseService,
        taskService: TaskService,
        config: DatabaseConfig,
    ): DatabaseDriver {

        return when (config.type.lowercase()) {

            "mongo" -> {
                val conn = MongoConnection(service, config.mongo.uri)
                MongoDriver(service, taskService, conn, config.mongo.database)
            }

            "mysql" -> {
                    MySQLDriver(
                    config.mysql.url,
                    config.mysql.user,
                    config.mysql.password
                )
            }

            "file" -> {
                FileDriver(core, config.file.path)
            }

            "memory" -> {
                MemoryDriver()
            }

            else -> throw IllegalArgumentException("Unknown db: ${config.type}")
        }
    }
}