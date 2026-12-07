package net.lazz.core.services.database.driver.mongo.health

import net.lazz.core.services.database.DatabaseService
import net.lazz.core.services.database.driver.mongo.connect.MongoConnection
import net.lazz.core.services.task.TaskService
import kotlin.time.Duration.Companion.minutes

class MongoHealthChecker(
    private val service: DatabaseService,
    private val mongo: MongoConnection,
    private val task: TaskService,
    private val onReconnect: () -> Unit
) {

    private val taskName = "mongo-health"
    private var lastState = true

    fun start() {

        service.log.info(" [MongoHealth] Monitoring started (5min)")

        task.runTimerAsync(taskName, 5.minutes) {

            try {
                val ok = mongo.checkConnection()

                if (ok != lastState) {
                    service.log.info(
                        if (ok) " [MongoHealth] Recovered"
                        else " [MongoHealth] Lost connection"
                    )
                    lastState = ok
                }

                if (!ok) {
                    service.log.info(" [MongoHealth] Reconnecting...")

                    mongo.reconnect()

                    if (mongo.isConnected()) {
                        service.log.info(" [MongoHealth] Reconnected")

                        onReconnect.invoke()

                    } else {
                        service.log.error(" [MongoHealth] Failed reconnect")
                    }
                }

            } catch (ex: Exception) {
                service.log.error(" [MongoHealth] Error")
                ex.printStackTrace()
            }
        }
    }

    fun stop() {
        task.cancel(taskName)
    }
}