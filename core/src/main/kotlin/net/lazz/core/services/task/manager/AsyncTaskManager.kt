package net.lazz.core.services.task.manager

import net.lazz.core.services.task.TaskService
import net.lazz.core.services.task.model.Task
import net.lazz.core.services.task.monitor.TaskProfiler
import net.lazz.core.services.task.monitor.TaskRuntimeType
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

class AsyncTaskManager(
    private val taskService: TaskService,
    private val profiler: TaskProfiler,
    threads: Int = maxOf(2, minOf(4, Runtime.getRuntime().availableProcessors() / 2))
) {

    private val executor = Executors.newScheduledThreadPool(threads)
    private val tasks = ConcurrentHashMap<String, Task>()

    fun run(name: String, profile: Boolean, task: () -> Unit) {
        cancel(name)

        val managedTask = Task(name, task)

        val future = executor.schedule({
            val result = safeRun(managedTask, profile)

            if (result.success && managedTask.isRunning()) {
                taskService.recordTaskFinished(name, TaskRuntimeType.ASYNC, result.durationMs)
            }

            if (!result.success) {
                taskService.recordTaskFailed(name, TaskRuntimeType.ASYNC, result.durationMs, result.failureReason)
            }

            managedTask.markFinished()
            tasks.remove(name)
        }, 0, TimeUnit.MILLISECONDS)

        managedTask.setFuture(future)
        tasks[name] = managedTask
        taskService.recordTaskActive(name, TaskRuntimeType.ASYNC)
    }

    fun runLater(name: String, delayMs: Long, profile: Boolean, task: () -> Unit) {
        cancel(name)

        val managedTask = Task(name, task)

        val future = executor.schedule({
            val result = safeRun(managedTask, profile)

            if (result.success && managedTask.isRunning()) {
                taskService.recordTaskFinished(name, TaskRuntimeType.ASYNC, result.durationMs)
            }

            if (!result.success) {
                taskService.recordTaskFailed(name, TaskRuntimeType.ASYNC, result.durationMs, result.failureReason)
            }

            managedTask.markFinished()
            tasks.remove(name)
        }, delayMs, TimeUnit.MILLISECONDS)

        managedTask.setFuture(future)
        tasks[name] = managedTask
        taskService.recordTaskActive(name, TaskRuntimeType.ASYNC)
    }

    fun runTimer(name: String, delayMs: Long, periodMs: Long, profile: Boolean, task: () -> Unit) {
        cancel(name)

        val managedTask = Task(name, task)

        val future = executor.scheduleAtFixedRate({
            val result = safeRun(managedTask, profile)

            if (!result.success) {
                taskService.recordTaskFailed(managedTask.name, TaskRuntimeType.ASYNC, result.durationMs, result.failureReason)
            }
        }, delayMs, periodMs, TimeUnit.MILLISECONDS)

        managedTask.setFuture(future)
        tasks[name] = managedTask
        taskService.recordTaskActive(name, TaskRuntimeType.ASYNC)
    }

    private data class ExecutionResult(
        val durationMs: Long,
        val success: Boolean,
        val failureReason: String = ""
    )

    private fun safeRun(task: Task, profile: Boolean): ExecutionResult {
        val start = System.nanoTime()
        var failure: Exception? = null

        try {
            task.run()
        } catch (e: Exception) {
            failure = e
            taskService.logger.error("[Task ERROR] ${task.name}")
            e.printStackTrace()
            if (e.suppressed.none { it is net.lazz.core.services.diagnostics.DiagnosticCaptureMarker }) {
                taskService.plugin.captureDiagnostic(
                    severity = net.lazz.api.diagnostics.DiagnosticSeverity.ERROR,
                    message = "Managed async task failed: ${task.name}",
                    throwable = e,
                    service = "TaskService",
                    operation = task.name,
                    category = "task"
                )
            }
        }

        val duration = System.nanoTime() - start
        val ms = duration / 1_000_000

        if (profile) {
            profiler.record(task.name, duration)
        }

        taskService.logger.debug("[Task] ${task.name} executed in ${ms}ms")

        if (ms > 50) {
            taskService.logger.debug("[LAG] Task ${task.name} took ${ms}ms")
        }

        return ExecutionResult(
            durationMs = ms,
            success = failure == null,
            failureReason = failure?.let { taskService.describeThrowable(it) }.orEmpty()
        )
    }

    fun cancel(name: String) {
        tasks.remove(name)?.let {
            it.cancel()
            taskService.recordTaskCancelled(name, TaskRuntimeType.ASYNC)
        }
    }

    fun cancelAll() {
        tasks.entries.toList().forEach { (name, task) ->
            task.cancel()
            taskService.recordTaskCancelled(name, TaskRuntimeType.ASYNC, "bulk_cancel")
        }
        tasks.clear()
    }

    fun getQueueSize(): Int = tasks.size

    fun getActiveThreads(): Int =
        (executor as ScheduledThreadPoolExecutor).activeCount

    fun getTaskNames(): List<String> {
        return tasks.keys().toList()
    }

    fun shutdown() {
        cancelAll()
        executor.shutdownNow()
    }
}
