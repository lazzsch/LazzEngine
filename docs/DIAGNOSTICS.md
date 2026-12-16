# Lazz Diagnostics

Lazz Diagnostics is a native LazzEngine service. It captures, groups, sanitizes, persists
and exposes operational incidents from the Core, native services, modules and managed
integrations. It does not replace the server console logger, the language system or
SmartInventory.

## Architecture

```
Core / native services / modules / managed callbacks
                     |
                     v
             capture + context (module ownership)
                     |
         classifier -> sanitizer -> fingerprint
                     |
              grouped IncidentRecord
                     |
        +------------+-------------+----------------+
        |                          |                |
  JSONL repository          HealthMonitor     NotificationDispatcher
  (async, bounded)          (off-thread)      (bounded queue, retries,
                                                  circuit breaker)
                                                   |
                                              Discord webhook(s)
```

- `DiagnosticsService` is the native service registered in `net.lazz.core.services`.
- `DiagnosticsApi` is the public contract exposed by `lazzengine-api`.
- `IncidentRepository` writes sanitized JSONL segments asynchronously.
- `HealthMonitor` runs registered active checks outside the main thread.
- `NotificationDispatcher` owns all Discord I/O; the game thread never performs HTTP.

## Severity

| Severity | Meaning | Discord default |
|---|---|---|
| `DEBUG` | Technical developer information | never |
| `INFO` | Informational event / recovery | optional |
| `WARNING` | Degraded but still working | optional |
| `ERROR` | Operation or feature failed | yes |
| `CRITICAL` | Essential service/module/server stability compromised | yes |

Automatic capture uses contextual defaults. Not every exception is `CRITICAL`:

- module load failure / core service startup failure / corruption: `CRITICAL`
- module enable, command, task, event, callback, provider failure: `ERROR`
- optional dependency, fallback, timeout, degraded health: `WARNING`

An explicit report may override the severity.

## Incident model

Incidents carry: incident id, short id, fingerprint, severity, administrative status,
server identity (id/name/network/environment/region/instance/description), source type,
module id/version, service, operation, exception type, sanitized message, class, method,
file, line, sanitized stack trace, cause chain, suppressed exceptions, thread, first/last
occurrence timestamps, occurrence count, structured attributes, correlation id,
notification state, acknowledgement/resolution actors, notes and status history. Missing
debug information is represented as `null`/`n/a`; the engine never invents a class,
method or line. The first extracted frame excludes diagnostics wrappers so the reported
line belongs to the relevant throwing code.

`incidentId` is globally unique (`LZ-<server-id>-<random>`). `shortId` (for example
`LZ-000143`) is the readable local administrative label.

## Grouping

The fingerprint uses module, service, operation, exception type, source class/method,
normalized message and relevant stack frames. UUIDs, timestamps, ids, quoted values and
variable numbers are normalized. Semantically different messages and different exception
types do not collapse.

Repeated failures increment `occurrences` and update `lastSeenAt` without writing one
full record per occurrence. Discord receives the first eligible notification plus
periodic summaries, not one message per repetition.

## Status lifecycle

`OPEN -> ACKNOWLEDGED -> INVESTIGATING -> RESOLVED` and `SUPPRESSED` are administrative
states. They are independent from operational health. Resolving an incident does **not**
mean the module/service is healthy, and a healthy service does not auto-resolve an
incident.

Resolved incidents can reopen on recurrence when `grouping.reopen-resolved: true`.
Suppression can be indefinite or time-limited.

## Capture points

- Core startup/shutdown and critical configuration failures.
- Native service `@OnLoad`, `@OnEnable`, `@OnDisable` failures.
- Module load/enable/disable/unload/reload failures.
- Managed module commands.
- Managed sync/async tasks (module-scheduled tasks are attributed through the module
  task adapter).
- Managed event listeners (through `EventBus.failureSink`).
- SmartInventory item provider failures (through `SmartInventory.failureSink`).
- Module code using `context.logger.error(message, throwable)`.
- Explicit `context.diagnostics.report(...)`.

Exceptions are still propagated; diagnostics observes, it does not swallow failures or
recover fatal JVM errors.

## Ownership and duplicate protection

- Module lifecycle/callbacks set a diagnostics context with the module id/version.
- Module-scheduled tasks pass through a per-module `TaskServiceApi` adapter, so a task
  failure is owned by the module even though the technical executor belongs to
  `TaskService`.
- A `DiagnosticCaptureMarker` prevents the generic task manager from recording the same
  failure again after the module adapter already captured it.
- Managed command failures are captured once by the command registry.
- Logger throwables create one incident; engine catch blocks log without a throwable and
  capture explicitly, avoiding double counting.
- If the technical origin and the responsible module differ, the exception stack shows
  the technical origin while `moduleId` identifies the owner.

Automatic capture only covers code executed through LazzEngine-managed mechanisms. Code
running on a module's own raw thread/executor, an unmanaged Bukkit listener, or a foreign
library must call `context.diagnostics.error(..., throwable = ex)` manually. Universal
capture outside managed boundaries is not promised.

## In-game administrative alerts

Optional alerts are delivered to online players with `lazzengine.diagnostics.notify`.
Configure under `diagnostics.notifications.in-game`:

- chat, action bar, sound;
- minimum severity;
- per-player cooldown;
- login summary;
- recovery alerts (off by default).

Alerts contain only the incident short id, severity, module/service and sanitized
message. Clicking the chat line opens `/lazz diagnostics view <id>`; hover shows server,
environment, network/region, instance, module/version, service and occurrences. No stack
trace or secret is sent in chat. Steady-state alerts use a cooldown; CRITICAL keeps a
small 5-second minimum instead of the normal cooldown.

## Configuration menu

`/lazz diagnostics menu` → settings exposes non-secret toggles for capture, severity,
grouping, retention, health checks, in-game alerts and Discord. Values are validated and
clamped before writing `diagnostics.yml`; the previous file is copied to
`diagnostics.yml.bak`. Webhook URLs and other credentials are never editable in the menu
and remain in `webhook-env`/protected configuration.

## Global server identity

Every incident carries the stable server identity from `server.*`:

- stable id and display name;
- network, environment, region;
- per-run instance id;
- optional description.

The identity is shown in the main diagnostics indicator, incident details, exports and
Discord embeds. Incident ids also include the server id plus a random component, so
different servers cannot collide even when they share a Discord channel. Short ids remain
local/readable administrative ids.

## Persistence and durability

Default location: `plugins/LazzEngine/diagnostics/incidents/incidents-YYYYMMDD.jsonl`.

- append-only JSONL, one sanitized snapshot per line, schema version in each line;
- asynchronous bounded writer (4,096 entries) so the game thread never blocks on disk;
- retention by days and maximum in-memory incidents;
- corrupt/partial lines are skipped during replay;
- latest record per incident wins on restart;
- final flush is time-bounded during shutdown.

Durability is best-effort, not transactional. A normal restart flushes queued writes.
An abrupt JVM kill can lose the last queued updates (and, at worst, leave a partially
written final line that is skipped safely on replay). Occurrences still in memory are not
guaranteed to survive a crash. Administrative states and occurrences that were already
written are replayed.

## Configuration

See `diagnostics.yml` in the plugin data folder (generated from the jar).

```yaml
server:
  id: "dayz-survival-01"
  name: "DayZ Survival #01"
  network: "VoxyGames"
  environment: "DEVELOPMENT"   # DEVELOPMENT|TESTING|STAGING|PRODUCTION
  region: "EU-West"
  instance-id: "survival-eu-01"

diagnostics:
  enabled: true
  capture:
    minimum-severity: "WARNING"
    module-lifecycle: true
    service-lifecycle: true
    managed-tasks: true
    managed-events: true
    managed-commands: true
    managed-callbacks: true
    logger-errors: true
    external-logs: false
  storage:
    enabled: true
    retention-days: 30
    maximum-incidents: 10000
    maximum-stacktrace-lines: 80
  grouping:
    enabled: true
    reopen-resolved: true
    summary-interval-seconds: 300
  health:
    enabled: true
    default-interval-seconds: 30
    default-timeout-seconds: 5
    failure-threshold: 3
  notifications:
    in-game:
      enabled: true
      chat: true
      action-bar: false
      sound: true
      sound-name: "entity.experience_orb.pickup"
      minimum-severity: "WARNING"
      cooldown-seconds: 60
      notify-on-login: true
      login-summary: true
      recovery: false
      summary-limit: 5
  discord:
    enabled: false
    username: "LazzEngine Diagnostics"
    avatar-url: ""
    notifications:
      new-incidents: true
      severity-escalation: true
      resolved-incidents: true
      recovery: true
      startup: false
      shutdown: false
      summaries: true
    rate-limit:
      enabled: true
      minimum-interval-seconds: 60
      maximum-messages-per-minute: 10
    message-updates:
      enabled: true
      interval-seconds: 60
    destinations:
      critical:
        enabled: true
        webhook-env: "LAZZ_DISCORD_CRITICAL_WEBHOOK"
        severities: [CRITICAL]
      errors:
        enabled: true
        webhook-env: "LAZZ_DISCORD_ERRORS_WEBHOOK"
        severities: [ERROR]
      warnings:
        enabled: false
        webhook-env: "LAZZ_DISCORD_WARNINGS_WEBHOOK"
        severities: [WARNING]
```

Server identity values can be overridden with `LAZZ_SERVER_ID`, `LAZZ_SERVER_NAME`,
`LAZZ_NETWORK`, `LAZZ_ENVIRONMENT`, `LAZZ_REGION` and `LAZZ_INSTANCE_ID`. Webhooks should
be supplied through environment variables (`webhook-env`), not committed to the file.

## Commands

```
/lazz diagnostics status
/lazz diagnostics list [severity] [status]
/lazz diagnostics view <id>
/lazz diagnostics acknowledge <id> [note]
/lazz diagnostics investigate <id> [note]
/lazz diagnostics resolve <id> [note]
/lazz diagnostics suppress <id> [minutes] [note]
/lazz diagnostics reopen <id> [note]
/lazz diagnostics export <id>
/lazz diagnostics discord status|test [destination]
/lazz diagnostics reload
/lazz diagnostics menu
```

## Permissions

```
lazzengine.diagnostics.all
lazzengine.diagnostics.view
lazzengine.diagnostics.logs
lazzengine.diagnostics.details
lazzengine.diagnostics.manage
lazzengine.diagnostics.resolve
lazzengine.diagnostics.suppress
lazzengine.diagnostics.export
lazzengine.diagnostics.discord
lazzengine.diagnostics.config
lazzengine.diagnostics.notify
```

## Security

Sanitization runs before persistence and again before external delivery. Webhooks,
tokens, passwords, authorization headers, connection strings, emails, player IPs and
local user paths are masked. Discord mentions are neutralized and `allowed_mentions` is
empty by default. The webhook URL is never displayed in commands, menus or reports.

Sanitization is best-effort: arbitrary text can still contain a secret that no pattern
recognizes. Do not send full configuration files or memory dumps to Discord.

## Limitations

- No real-player or production-world validation.
- External Minecraft log interception is not enabled in this release
  (`capture.external-logs` remains `false`); the engine does not wrap the global logger.
- Authorized Discord mentions are intentionally not exposed in RC.4; `allowed_mentions`
  is always empty and `@everyone`/`@here` are neutralized.
- Discord message updates are implemented with PATCH and stored message ids; updates are
  throttled and fall back to periodic summaries if the message is deleted or cannot be
  edited.
- The diagnostics settings menu exposes capture, severity, grouping, retention, health,
  in-game alert and Discord options. History/export/incident actions remain available
  through the diagnostics centre and commands.
- Graphical menu validation was performed only through unit/compile and headless
  lifecycle checks, not with a connected graphical client.
- JSONL is intentionally local; no external database or distributed sink is implemented.
