# Diagnostics API

Public package: `net.lazz.api.diagnostics` in `net.lazz:lazzengine-api:2.0.0-rc.5`.
Obtain the module-scoped instance from `context.diagnostics`. It automatically attributes
reports to the owning module and removes health checks on unload. Global access is also
possible through `engine.requireService(DiagnosticsApi::class)` for administrative code;
modules should prefer the scoped context.

## Contracts

| Type | Purpose |
|---|---|
| `DiagnosticsApi` | Report incidents/health, register checks, query, manage status, subscribe |
| `DiagnosticSeverity` | `DEBUG`, `INFO`, `WARNING`, `ERROR`, `CRITICAL` |
| `DiagnosticStatus` | `OPEN`, `ACKNOWLEDGED`, `INVESTIGATING`, `RESOLVED`, `SUPPRESSED` |
| `DiagnosticSourceType` | `CORE`, `SERVICE`, `MODULE`, `INTEGRATION`, `EXTERNAL`, `UNKNOWN` |
| `HealthStatus` | `HEALTHY`, `DEGRADED`, `UNHEALTHY`, `FAILED`, `STARTING`, `STOPPING`, `DISABLED`, `UNKNOWN` |
| `ServerEnvironment` | `DEVELOPMENT`, `TESTING`, `STAGING`, `PRODUCTION` |
| `HealthCheck` | Functional interface `check(): HealthCheckResult` |
| `HealthCheckResult` | Status, message, attributes; `healthy/degraded/unhealthy/failed` |
| `DiagnosticSnapshot` | Immutable sanitized incident view |
| `HealthSnapshot` | Current health of a module/service |
| `DiagnosticStatistics` | Aggregated counts for menus/overview |
| `DiagnosticEvent` | Immutable event (`CREATED`, `UPDATED`, `SEVERITY_CHANGED`, `STATUS_CHANGED`, `RESOLVED`, `HEALTH_CHANGED`) |
| `DiagnosticServerInfo` | Stable server identity |

### DiagnosticsApi methods

```kotlin
fun report(
    severity: DiagnosticSeverity,
    message: String,
    service: String? = null,
    operation: String? = null,
    throwable: Throwable? = null,
    attributes: Map<String, Any?> = emptyMap(),
    moduleId: String? = null,
    correlationId: String? = null
): DiagnosticSnapshot

fun info(message: String, service: String? = null, operation: String? = null,
         attributes: Map<String, Any?> = emptyMap()): DiagnosticSnapshot
fun warning(message: String, service: String? = null, operation: String? = null,
            throwable: Throwable? = null, attributes: Map<String, Any?> = emptyMap()): DiagnosticSnapshot
fun error(...): DiagnosticSnapshot
fun critical(...): DiagnosticSnapshot

fun reportHealth(service: String, status: HealthStatus, message: String? = null,
                 attributes: Map<String, String> = emptyMap(), moduleId: String? = null)

fun registerHealthCheck(
    id: String,
    interval: java.time.Duration,
    timeout: java.time.Duration = java.time.Duration.ofSeconds(5),
    moduleId: String? = null,
    check: HealthCheck
): AutoCloseable

fun incidentsForModule(moduleId: String, limit: Int = 100): List<DiagnosticSnapshot>
fun incidentsForService(service: String, limit: Int = 100): List<DiagnosticSnapshot>
fun incident(incidentId: String): DiagnosticSnapshot?

fun acknowledge(incidentId: String, actor: String, note: String? = null): Boolean
fun investigate(incidentId: String, actor: String, note: String? = null): Boolean
fun resolve(incidentId: String, actor: String, note: String? = null): Boolean
fun suppress(incidentId: String, actor: String, note: String? = null, duration: Duration? = null): Boolean
fun reopen(incidentId: String, actor: String, note: String? = null): Boolean

fun healthForModule(moduleId: String): HealthSnapshot?
fun healthForService(service: String): HealthSnapshot?
fun moduleHealth(): List<HealthSnapshot>
fun serviceHealth(): List<HealthSnapshot>
fun statistics(): DiagnosticStatistics
fun serverInfo(): DiagnosticServerInfo
fun subscribe(listener: (DiagnosticEvent) -> Unit): AutoCloseable
```

`DiagnosticSnapshot` fields: `incidentId`, `shortId`, `fingerprint`, `severity`, `status`,
`server`, `sourceType`, `moduleId`, `moduleVersion`, `service`, `operation`,
`exceptionType`, `message`, `className`, `methodName`, `fileName`, `lineNumber`,
`stackTrace`, `causeChain`, `suppressed`, `thread`, `firstSeenAt`, `lastSeenAt`,
`occurrences`, `attributes`, `correlationId`, `notificationState`, `acknowledgedBy`,
`resolvedBy`, `notes`.

`HealthSnapshot` fields: `moduleId`, `service`, `status`, `message`, `lastCheckedAt`,
`consecutiveFailures`, `lastError`, `recoveredAt`, `activeIncidents`.

`DiagnosticStatistics` fields: `totalIncidents`, `openIncidents`, `criticalIncidents`,
`errorIncidents`, `warningIncidents`, `resolvedIncidents`, `suppressedIncidents`,
`degradedModules`, `unavailableServices`, `pendingNotifications`,
`droppedNotifications`.

`DiagnosticServerInfo`: `id`, `name`, `network`, `environment`, `region`, `instanceId`,
`description`.

## Kotlin examples

### Manual incident report with structured context

```kotlin
class HologramRenderer(
    private val context: net.lazz.api.module.ModuleContext
) {
    fun update(id: String) {
        try {
            // render/update work
        } catch (failure: Throwable) {
            context.diagnostics.error(
                message = "Failed to update hologram",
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

### Severity helpers

```kotlin
context.diagnostics.warning("Optional cache unavailable", service = "Cache")
context.diagnostics.error("Render failed", service = "Renderer", throwable = ex)
context.diagnostics.critical("Persistence unavailable", service = "Database", throwable = ex)
context.diagnostics.info("Renderer recovered", service = "Renderer")
```

### Health reporting and active check

```kotlin
context.diagnostics.reportHealth(
    service = "HologramRenderer",
    status = HealthStatus.DEGRADED,
    message = "Packet rendering temporarily unavailable",
    attributes = mapOf("queued" to "12")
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

The handle is tracked as a module resource and closed on unload. Closing it earlier
removes the check.

### Query, statistics and administrative actions

```kotlin
val mine = context.diagnostics.incidentsForModule(context.moduleId, limit = 50)
val open = context.diagnostics.statistics().openIncidents
val health = context.diagnostics.healthForModule(context.moduleId)

val first = mine.firstOrNull()
if (first != null) {
    context.diagnostics.acknowledge(first.incidentId, actor = "admin")
    context.diagnostics.resolve(first.incidentId, actor = "admin", note = "fixed")
    context.diagnostics.suppress(
        first.incidentId,
        actor = "admin",
        duration = Duration.ofMinutes(30)
    )
}
```

### Events

```kotlin
val subscription = context.diagnostics.subscribe { event ->
    when (event.type) {
        DiagnosticEvent.Type.CREATED ->
            context.logger.info("New incident ${event.incident?.shortId}")
        DiagnosticEvent.Type.HEALTH_CHANGED ->
            context.logger.info("Health changed: ${event.health?.status}")
        else -> Unit
    }
}
context.trackResource("diagnostics-events", subscription)
```

Events are sanitized immutable snapshots. Listener failures are isolated and do not create
recursive incidents. The listener runs on the thread that produced the event; keep it
short.

## Java examples

Kotlin default parameters are not available to Java; pass all parameters explicitly.

```java
import net.lazz.api.diagnostics.*;
import net.lazz.api.module.ModuleContext;

import java.time.Duration;
import java.util.Map;

class JavaRenderer {
    private final ModuleContext context;

    JavaRenderer(ModuleContext context) {
        this.context = context;
    }

    void update(String id, Throwable failure) {
        context.getDiagnostics().report(
            DiagnosticSeverity.ERROR,
            "Failed to update hologram",
            "HologramRenderer",
            "updateHologram",
            failure,
            Map.of("hologramId", id),
            context.getModuleId(),
            null
        );
    }

    void health() {
        DiagnosticsApi diagnostics = context.getDiagnostics();
        diagnostics.reportHealth(
            "HologramRenderer",
            HealthStatus.DEGRADED,
            "Packet rendering temporarily unavailable",
            Map.of(),
            context.getModuleId()
        );

        AutoCloseable handle = diagnostics.registerHealthCheck(
            "renderer-health",
            Duration.ofSeconds(30),
            Duration.ofSeconds(5),
            context.getModuleId(),
            () -> rendererReady
                ? HealthCheckResult.Companion.healthy("ready")
                : HealthCheckResult.Companion.unhealthy("stalled")
        );
    }

    private boolean rendererReady = true;
}
```

## Ownership and threading

- `context.diagnostics` forces reports to the module id and version; health checks are
  registered as module resources and removed on unload.
- Explicit `moduleId` is available on the global API for Core/administrative usage;
  module code should not impersonate another module.
- Reporting is safe from any thread.
- Health checks execute on the diagnostics scheduler, not the main thread, with timeout
  and non-concurrency protection.
- Subscriber callbacks run on the producing thread; keep them short and non-blocking.
- Discord and JSONL I/O never run on the main thread.

## Automatic versus manual capture

Automatic capture covers module/service lifecycle, managed commands, managed tasks,
event-bus listeners, SmartInventory providers and module logger throwables
(`context.logger.error(message, throwable)`). Failures outside those managed boundaries
must be reported manually with `context.diagnostics.error(..., throwable = failure)`.

## Compatibility

RC4 is additive: RC3 consumers load on RC4 without recompilation, and the public jar
contains only `net.lazz.api.*`. See [Compatibility](COMPATIBILITY.md).
