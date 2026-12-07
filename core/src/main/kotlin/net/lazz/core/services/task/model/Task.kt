package net.lazz.core.services.task.model

import java.util.concurrent.ScheduledFuture
import java.util.concurrent.atomic.AtomicBoolean
import org.bukkit.scheduler.BukkitTask

class Task(
    val name: String,
    private val action: () -> Unit
) {

    private var future: ScheduledFuture<*>? = null
    private var bukkitTask: BukkitTask? = null
    private val running = AtomicBoolean(true)

    fun run() {
        if (!running.get()) return
        action()
    }

    fun setFuture(future: ScheduledFuture<*>) {
        this.future = future
    }

    fun setBukkitTask(task: BukkitTask) {
        this.bukkitTask = task
    }

    fun cancel() {
        running.set(false)
        future?.cancel(true)
        bukkitTask?.cancel()
    }

    fun markFinished() {
        running.set(false)
    }

    fun isRunning(): Boolean = running.get()
}
