# Diagnostics API

Public contract: `net.lazz.api.diagnostics.DiagnosticsApi`. Obtain the module-scoped
instance with `context.diagnostics`; it automatically attributes reports to the module and
unloads its health checks.

## Kotlin — reports and attributes

```kotlin
class HologramRenderer(
    private val context: ModuleContext
) {
    fun update(id: String, hologram: Any) {
        try {
            // render...
        } catch (failure: Throwable) {
            context.diagnostics.report(
                severity = DiagnosticSeverity.ERROR,
                message = "Failed to update hologram metadata",
                service = "HologramRenderer",
                operation = "updateHologram",
                throwable = failure,
                attributes = mapOf("hologramId" to id)
            )
            throw failure
        }
    }
}
```

Convenience helpers:

```kotlin
context.diagnostics.warning("Optional cache unavailable", service = "Cache")
context.diagnostics.error("Render failed", service = "Renderer", throwable = ex)
context.diagnostics.critical("Persistence unavailable", service = "Database", throwable = ex)
```

## Kotlin — health

```kotlin
context.diagnostics.reportHealth(
    service = "HologramRenderer",
    status = HealthStatus.DEGRADED,
    message = "Packet rendering temporarily unavailable",
    attributes = mapOf("packets" to "queued")
)

val handle = context.diagnostics.registerHealthCheck(
    id = "renderer-health",
    interval = Duration.ofSeconds(30),
    timeout = Duration.ofSeconds(5)
) {
    if (rendererReady) HealthCheckResult.healthy()
    else HealthCheckResult.unhealthy("Renderer stalled")
}
```

The handle is tracked as a module resource; unload removes it. `handle.close()` also
removes it earlier.

## Kotlin — query and status actions

```kotlin
val mine = context.diagnostics.incidentsForModule(context.moduleId, limit = 50)
val health = context.diagnostics.healthForModule(context.moduleId)

context.diagnostics.acknowledge(mine.first().incidentId, actor = "admin")
context.diagnostics.resolve(mine.first().incidentId, actor = "admin", note = "fixed")
context.diagnostics.suppress(
    mine.first().incidentId,
    actor = "admin",
    duration = Duration.ofMinutes(30)
)
```

## Kotlin — events

```kotlin
val subscription = context.diagnostics.subscribe { event ->
    if (event.type == DiagnosticEvent.Type.CREATED) {
        context.logger.info("New incident ${event.incident?.shortId}")
    }
}
// close on module unload, or track it:
context.trackResource("diagnostics-events", subscription)
```

Events are sanitized immutable snapshots. Listener failures are isolated and never create
recursive diagnostics.

## Java — report and health

```java
DiagnosticsApi diagnostics = ...; // from your injected module context

diagnostics.report(
    DiagnosticSeverity.ERROR,
    "Failed to update hologram",
    "HologramRenderer",
    "updateHologram",
    failure,
    java.util.Map.of("hologramId", id),
    context.getModuleId(),
    null
);

diagnostics.reportHealth(
    "HologramRenderer",
    HealthStatus.DEGRADED,
    "Packet rendering temporarily unavailable",
    java.util.Map.of(),
    context.getModuleId()
);
```

## Java — health check

```java
AutoCloseable handle = diagnostics.registerHealthCheck(
    "renderer-health",
    java.time.Duration.ofSeconds(30),
    java.time.Duration.ofSeconds(5),
    context.getModuleId(),
    () -> rendererReady
        ? HealthCheckResult.Companion.healthy("ready")
        : HealthCheckResult.Companion.unhealthy("stalled")
);
```

## Compatibility

The RC.4 API is additive. A module compiled against RC.3 can load and run on RC.4 without
recompilation as long as it does not use the new members. The public jar contains only
`net.lazz.api.*`; Core implementation classes are never exposed.

## Threading

- Reports are safe from any thread.
- Health checks run on the diagnostics scheduler, never on the main thread.
- Subscriber callbacks run on the thread that produced the event; keep them short.
- Discord and disk I/O are always asynchronous.
