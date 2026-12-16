# Health Monitoring

Health state is separate from incident status and from the module lifecycle state. It is
tracked by `HealthMonitor` inside the native `DiagnosticsService`.

## Statuses

| Status | Meaning |
|---|---|
| `HEALTHY` | Operational and no active incident pressure |
| `DEGRADED` | Working with reduced capability, warnings or active incidents |
| `UNHEALTHY` | Significant failures, repeated checks failing |
| `FAILED` | Lifecycle failed / essential capability unavailable |
| `STARTING` | Lifecycle is loading/enabling |
| `STOPPING` | Lifecycle is disabling/unloading |
| `DISABLED` | Intentionally disabled; not a defect |
| `UNKNOWN` | Not enough information |

A single error normally marks `DEGRADED`, not `FAILED`. `FAILED` is reserved for a
failed lifecycle or an explicit owner report. Intentionally disabled modules remain
`DISABLED`.

## Automatic sources

- Module lifecycle transitions (`LOADED`, `ENABLED`, `DISABLED`, `UNLOADED`, `FAILED`).
- Native service lifecycle (`@OnLoad/@OnEnable/@OnDisable` results).
- Active incident pressure: active incidents mark the module/service `DEGRADED`; when no
  active incident remains, a non-terminal state returns to `HEALTHY`.
- Module explicit `context.diagnostics.reportHealth(...)`.

## Active checks

```kotlin
context.diagnostics.registerHealthCheck(
    id = "renderer-health",
    interval = Duration.ofSeconds(30),
    timeout = Duration.ofSeconds(5)
) {
    if (rendererReady) HealthCheckResult.healthy()
    else HealthCheckResult.degraded("Renderer is warming up")
}
```

- Runs off the main thread on a dedicated diagnostics scheduler.
- Each check has its own timeout; a timeout produces `FAILED` for that check.
- The same check cannot run concurrently with itself.
- The returned `AutoCloseable` removes the check.
- In a module, the scoped wrapper also registers it as a module resource, so unload
  removes it automatically.
- A check is only reported as an incident when it transitions into a bad state; repeated
  bad evaluations increment the existing incident instead of creating new ones.

## Reporting recovery

```kotlin
context.diagnostics.reportHealth(
    service = "HologramRenderer",
    status = HealthStatus.HEALTHY,
    message = "Packet rendering restored"
)
```

The owner can also return from a failing active check to `HealthCheckResult.healthy(...)`.
The next evaluation records a recovery notification opportunity if configured. The
administrative incident status remains independent; an admin can still resolve the
related incident separately.

## Health vs. incidents

- Health = current operational condition.
- Incident = grouped problem with administrative lifecycle.
- Resolving an incident does not restore health.
- A healthy check does not auto-resolve an incident.
- Recovery notifications can be sent for a recovered service, but the admin status stays
  independent.

## Service health in menus

`DiagnosticsMenu` exposes module and service health. Each entry shows status, message,
consecutive failures, active incidents, last error and last check time. Clicking opens the
related incident list. The engine never restarts services automatically; recovery is an
explicit administrative action or an owner-reported state change.
