# Task API

`TaskService` is LazzEngine's managed scheduler. Modules use the public `TaskServiceApi`
contract instead of creating raw Bukkit schedulers or threads.

## Contract

```kotlin
interface TaskServiceApi {
    fun runSync(name: String, profile: Boolean = true, task: () -> Unit)
    fun runSyncLater(name: String, delayTicks: Long, profile: Boolean = true, task: () -> Unit)
    fun runTimerSync(
        name: String,
        delayTicks: Long,
        periodTicks: Long,
        profile: Boolean = true,
        task: () -> Unit
    )
    fun runAsync(name: String, profile: Boolean = true, task: () -> Unit)
    fun runAsyncLater(name: String, delay: kotlin.time.Duration, profile: Boolean = true, task: () -> Unit)
    fun runTimerAsync(name: String, interval: kotlin.time.Duration, profile: Boolean = true, task: () -> Unit)
    fun cancel(name: String)
}
```

`profile` controls timing profiling for the task name. Task names should be unique within
the Core task registry; reusing a name may replace/cancel the previous managed task for
that name. `cancel(name)` removes the managed sync/async/system task with that name.

## Threading rules

| Method | Execution thread | Safe for Bukkit API? |
|---|---|---|
| `runSync`, `runSyncLater`, `runTimerSync` | Paper main thread | Yes |
| `runAsync`, `runAsyncLater`, `runTimerAsync` | Engine async pool | **No** |

Never touch players, worlds, blocks, entities or inventories from async tasks. If async
work needs Bukkit operations, return to the main thread with `runSync` or
`runSyncLater`.

Keep long I/O, HTTP and database work off the main thread. The async pool is bounded; do
not block it indefinitely.

## Kotlin examples

```kotlin
class MyModule(
    context: ModuleContext,
    private val tasks: TaskServiceApi
) : AbstractModule("mymodule", context) {

    override fun onEnable() {
        tasks.runSync("mymodule-init") {
            // main thread
        }

        tasks.runSyncLater("mymodule-later", 40L) {
            // main thread, 2 seconds later
        }

        tasks.runTimerSync("mymodule-hud", 0L, 20L) {
            // every second on main thread
        }

        tasks.runAsync("mymodule-load") {
            // async thread: no Bukkit calls
            val result = readSomething()
            tasks.runSync("mymodule-apply") {
                applyResult(result)
            }
        }

        tasks.runAsyncLater("mymodule-retry", Duration.ofSeconds(5)) { retry() }
        tasks.runTimerAsync("mymodule-cleanup", Duration.ofMinutes(5)) { cleanCache() }
    }

    override fun onDisable() {
        tasks.cancel("mymodule-hud")
        tasks.cancel("mymodule-retry")
        tasks.cancel("mymodule-cleanup")
    }
}
```

In Java, call `TaskServiceApi` methods; Kotlin function types are ordinary function
interfaces (`Function0<Unit>` / `Function0<kotlin.Unit>`), returning `Unit.INSTANCE` when
required by the Java compiler.

## Ownership and cleanup

Constructor-injected `TaskServiceApi` into a module is wrapped by a per-module adapter.
The adapter attaches a diagnostics context to each task body, so a failure is attributed
to the owning module and not only to the technical `TaskService` executor.

`TaskService` itself is Core-owned and lives for the server lifetime. Task names are not
automatically scoped to a module and are **not automatically cancelled on unload**. Modules
must:

- call `tasks.cancel(name)` for every repeating/async task they own in `onDisable`; or
- use Bukkit tasks and call `trackTask(bukkitTask)` so the module resource registry cancels
  them automatically.

Forgetting to cancel repeating tasks can cause callbacks against an unloaded module
generation. Prefer named tasks and deterministic cleanup.

Health checks are a separate feature: use `context.diagnostics.registerHealthCheck(...)`
for periodic health evaluation; those handles are automatically tracked and removed on
unload.

## Exceptions and diagnostics

Managed task failures are captured with `ERROR`, module ownership when available and the
task name as operation. The task manager records failure/runtime lifecycle events for its
admin menus. Exceptions are not silently hidden; check diagnostics/logs after task errors.
Do not call `System.exit`, interrupt the main thread, or use retry loops without limits.

## Background systems

Core itself uses `TaskService` for internal systems (cooldowns, task profiling, restart
monitoring), while `Schedule`/periodic services use bounded executors. Modules should not
access those Core internals. If a module needs a repeating background operation, use
`runTimerAsync` with a reasonable interval and explicit cancellation, or use its own
tracked executor and `trackExecutor`/`trackResource`.

See [Module Development](MODULE_DEVELOPMENT.md), [Diagnostics](DIAGNOSTICS.md) and
[Configuration](CONFIGURATION.md).
