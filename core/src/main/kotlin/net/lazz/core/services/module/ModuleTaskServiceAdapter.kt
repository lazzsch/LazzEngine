package net.lazz.core.services.module

import net.lazz.api.diagnostics.DiagnosticSourceType
import net.lazz.api.service.TaskServiceApi
import net.lazz.core.Core
import net.lazz.core.services.diagnostics.IncidentContext
import kotlin.time.Duration

/**
 * Per-module task facade. Tasks scheduled by a module run with a diagnostics context, so
 * failures are attributed to the module without relying on package-name heuristics.
 */
class ModuleTaskServiceAdapter(
    private val plugin: Core,
    private val moduleId: String,
    private val moduleVersion: String?,
    private val delegate: TaskServiceApi
) : TaskServiceApi {

    private fun <T> scoped(operation: String, block: () -> T): T {
        val diagnostics = plugin.diagnosticsOrNull()
            ?: return block()
        return diagnostics.withContext(
            IncidentContext(
                sourceType = DiagnosticSourceType.MODULE,
                moduleId = moduleId,
                moduleVersion = moduleVersion,
                operation = operation,
                category = "task"
            )
        ) {
            try {
                block()
            } catch (failure: Throwable) {
                if (failure is InterruptedException ||
                    failure is java.util.concurrent.CancellationException ||
                    failure is VirtualMachineError ||
                    failure is ThreadDeath
                ) {
                    throw failure
                }
                diagnostics.capture(
                    severity = net.lazz.api.diagnostics.DiagnosticSeverity.ERROR,
                    message = "Managed module task failed: $operation",
                    throwable = failure,
                    category = "task",
                    moduleId = moduleId,
                    operation = operation
                )
                failure.addSuppressed(net.lazz.core.services.diagnostics.DiagnosticCaptureMarker())
                throw failure
            }
        }
    }

    override fun runSync(name: String, profile: Boolean, task: () -> Unit) =
        delegate.runSync(name, profile) { scoped(name) { task() } }

    override fun runSyncLater(name: String, delayTicks: Long, profile: Boolean, task: () -> Unit) =
        delegate.runSyncLater(name, delayTicks, profile) { scoped(name) { task() } }

    override fun runTimerSync(name: String, delayTicks: Long, periodTicks: Long, profile: Boolean, task: () -> Unit) =
        delegate.runTimerSync(name, delayTicks, periodTicks, profile) { scoped(name) { task() } }

    override fun runAsync(name: String, profile: Boolean, task: () -> Unit) =
        delegate.runAsync(name, profile) { scoped(name) { task() } }

    override fun runAsyncLater(name: String, delay: Duration, profile: Boolean, task: () -> Unit) =
        delegate.runAsyncLater(name, delay, profile) { scoped(name) { task() } }

    override fun runTimerAsync(name: String, interval: Duration, profile: Boolean, task: () -> Unit) =
        delegate.runTimerAsync(name, interval, profile) { scoped(name) { task() } }

    override fun cancel(name: String) = delegate.cancel(name)
}
