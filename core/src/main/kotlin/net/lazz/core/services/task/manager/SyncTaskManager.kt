package net.lazz.core.services.task.manager

import net.lazz.core.services.task.TaskService
import net.lazz.core.services.task.model.Task
import net.lazz.core.services.task.monitor.TaskProfiler
import net.lazz.core.services.task.monitor.TaskRuntimeType
import org.bukkit.Bukkit
import java.util.concurrent.ConcurrentHashMap

class SyncTaskManager(
    private val taskService: TaskService,
    private val profiler: TaskProfiler
) {

    private val tasks = ConcurrentHashMap<String, Task>()

    fun run(name: String, profile: Boolean, task: () -> Unit) {
        cancel(name)

        val managedTask = Task(name, task)

        val bukkitTask = Bukkit.getScheduler().runTask(taskService.plugin, Runnable {
            val result = safeRun(name, task, profile)

            if (result.success && managedTask.isRunning()) {
                taskService.recordTaskFinished(name, TaskRuntimeType.SYNC, result.durationMs)
            }

            if (!result.success) {
                taskService.recordTaskFailed(name, TaskRuntimeType.SYNC, result.durationMs, result.failureReason)
            }

            managedTask.markFinished()
            tasks.remove(name)
        })

        managedTask.setBukkitTask(bukkitTask)
        tasks[name] = managedTask
        taskService.recordTaskActive(name, TaskRuntimeType.SYNC)
    }

    fun runLater(name: String, delayTicks: Long, profile: Boolean, task: () -> Unit) {
        cancel(name)

        val managedTask = Task(name, task)

        val bukkitTask = Bukkit.getScheduler().runTaskLater(taskService.plugin, Runnable {
            val result = safeRun(name, task, profile)

            if (result.success && managedTask.isRunning()) {
                taskService.recordTaskFinished(name, TaskRuntimeType.SYNC, result.durationMs)
            }

            if (!result.success) {
                taskService.recordTaskFailed(name, TaskRuntimeType.SYNC, result.durationMs, result.failureReason)
            }

            managedTask.markFinished()
            tasks.remove(name)
        }, delayTicks)

        managedTask.setBukkitTask(bukkitTask)
        tasks[name] = managedTask
        taskService.recordTaskActive(name, TaskRuntimeType.SYNC)
    }

    fun runTimer(name: String, delayTicks: Long, periodTicks: Long, profile: Boolean, task: () -> Unit) {
        cancel(name)

        val managedTask = Task(name, task)

        val bukkitTask = Bukkit.getScheduler().runTaskTimer(taskService.plugin, Runnable {
            val result = safeRun(name, task, profile)

            if (!result.success) {
                taskService.recordTaskFailed(name, TaskRuntimeType.SYNC, result.durationMs, result.failureReason)
            }
        }, delayTicks, periodTicks)

        managedTask.setBukkitTask(bukkitTask)
        tasks[name] = managedTask
        taskService.recordTaskActive(name, TaskRuntimeType.SYNC)
    }

    private data class ExecutionResult(
        val durationMs: Long,
        val success: Boolean,
        val failureReason: String = ""
    )

    private fun safeRun(name: String, task: () -> Unit, profile: Boolean): ExecutionResult {
        val start = System.nanoTime()
        var failure: Exception? = null

        try {
            task()
        } catch (e: Exception) {
            failure = e
            taskService.logger.error("Â§c[SyncTask ERROR] $name")
            e.printStackTrace()
            if (e.suppressed.none { it is net.lazz.core.services.diagnostics.DiagnosticCaptureMarker }) {
                taskService.plugin.captureDiagnostic(
                    severity = net.lazz.api.diagnostics.DiagnosticSeverity.ERROR,
                    message = "Managed sync task failed: $name",
                    throwable = e,
                    service = "TaskService",
                    operation = name,
                    category = "task"
                )
            }
        }

        val duration = System.nanoTime() - start
        val ms = duration / 1_000_000

        if (profile) {
            profiler.record(name, duration)
        }

        taskService.logger.debug("[SyncTask] $name executed in ${ms}ms")

        if (ms > 50) {
            taskService.logger.debug("[LAG][SYNC] $name took ${ms}ms")
        }

        return ExecutionResult(
            durationMs = ms,
            success = failure == null,
            failureReason = failure?.let { taskService.describeThrowable(it) }.orEmpty()
        )
    }

    fun getTaskNames(): List<String> {
        return tasks.keys().toList()
    }

    fun cancel(name: String) {
        tasks.remove(name)?.let {
            it.cancel()
            taskService.recordTaskCancelled(name, TaskRuntimeType.SYNC)
        }
    }

    fun cancelAll() {
        tasks.entries.toList().forEach { (name, task) ->
            task.cancel()
            taskService.recordTaskCancelled(name, TaskRuntimeType.SYNC, "bulk_cancel")
        }
        tasks.clear()
    }
}
