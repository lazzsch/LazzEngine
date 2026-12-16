# Configuration

LazzEngine stores runtime configuration under `plugins/LazzEngine/`. Files are created
on first start with safe defaults. Edit them while the server is stopped or use the
documented reload commands.

## Configuration files

| File | Owner | Reload |
|---|---|---|
| `config.yml` | Core/logging/language/module extraction | `/lazz diagnostics reload` does not reload config.yml; restart or use service reload paths |
| `database.yml` | DatabaseService | restart/re-enable service |
| `restart.yml` | RestartService | `/vrestart reload` or restart menu control |
| `diagnostics.yml` | DiagnosticsService | `/lazz diagnostics reload` or settings menu |
| `modules.yml` | Module enable state | automatic save on enable/disable |
| `modules/<id>/...` | Module-owned config/messages | module/File/Language APIs |

Keep files readable only to the server process/administrators. Never place webhook URLs,
tokens or private credentials in tracked source files.

## config.yml

Default structure:

```yaml
core-debug: false

log-settings:
  userservice:
    verbose: true
    debug: false
  # additional channels are added as services log

language-default: "pt_br"
```

- `core-debug`: toggles verbose Core debug logging.
- `log-settings.<channel>.verbose`: toggles `info` output for that log prefix.
- `log-settings.<channel>.debug`: toggles `debug` output.
- `language-default`: default fallback language code (`pt_br`, `en_us`, etc.).
- `module-resource-max-bytes` (optional, not in default file): maximum extracted bytes
  per module; default 64 MiB. Used by resource extraction zip-bomb protection.

## database.yml

```yaml
database:
  type: file              # file | memory | mongo | mysql
  multi-server: false     # only effective for mongo/mysql

  collections:
    global: "users"
    server: "fullpvp"

  mongo:
    uri: "mongodb://127.0.0.1:27017"
    database: "voxygames"

  mysql:
    url: "jdbc:mysql://localhost:3306/test"
    user: "root"
    password: "change-me"

  file:
    path: "data/"
```

- `file`: local file-backed provider under `plugins/LazzEngine/<path>`.
- `memory`: non-persistent; suitable only for development/tests.
- `mongo` / `mysql`: external providers; supports multi-server mode when configured and
  enabled.
- `collections.global` stores shared user data; `collections.server` selects a
  server-specific collection in multi-server Mongo/MySQL mode.
- Protect MongoDB URIs and MySQL passwords with filesystem permissions; do not commit
  real credentials. This file is loaded by the native `DatabaseService`.

## restart.yml

```yaml
restart:
  enabled: true
  times:
    - 06:00
    - 17:00
  timing:
    join_lock_seconds: 60
    post_empty_delay_seconds: 30
  action:
    mode: "KICK"            # KICK | LOBBY
    lobby_servers:
      - "lobby1"
      - "lobby2"
    lobby_transfer_timeout_seconds: 10
  sounds:
    warning: "NOTE_PLING"
    restart: "WITHER_SHOOT"
```

Controls scheduled restarts, join locking before restart, countdown behavior, final
action and lobby transfer fallback. Available through `/vrestart` and the restart menus.

## diagnostics.yml

See [Diagnostics](DIAGNOSTICS.md), [Health Monitoring](HEALTH_MONITORING.md) and
[Discord Integration](DISCORD_INTEGRATION.md) for behavior and examples. Default content:

```yaml
server:
  id: "lazz-local"
  name: "LazzEngine Local"
  network: ""
  environment: "DEVELOPMENT"   # DEVELOPMENT | TESTING | STAGING | PRODUCTION
  region: ""
  instance-id: ""
  description: ""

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
        minimum-interval-seconds: 0
        maximum-messages-per-minute: 10
      errors:
        enabled: true
        webhook-env: "LAZZ_DISCORD_ERRORS_WEBHOOK"
        severities: [ERROR]
        minimum-interval-seconds: 30
        maximum-messages-per-minute: 10
      warnings:
        enabled: false
        webhook-env: "LAZZ_DISCORD_WARNINGS_WEBHOOK"
        severities: [WARNING]
        minimum-interval-seconds: 60
        maximum-messages-per-minute: 5
```

### Server identity

`server.id` is the stable server identifier; `server.name` is the display name.
`instance-id` may distinguish one execution/instance (for example a container or region
node). `network`, `environment` and `region` provide context for multi-server alerting.
The identity is embedded in incidents, exports and Discord embeds.

Environment variables can override identity values without editing the file:

```text
LAZZ_SERVER_ID
LAZZ_SERVER_NAME
LAZZ_NETWORK
LAZZ_ENVIRONMENT
LAZZ_REGION
LAZZ_INSTANCE_ID
```

`diagnostics.server.environment` is an operational label (`DEVELOPMENT`, `TESTING`,
`STAGING`, `PRODUCTION`). It is **not** the build flag `production=true` in
`core/version.txt`; the latter guards artifact packaging only.

### Settings menu validation

`/lazz diagnostics menu` → settings changes non-secret options (capture, severity,
grouping, retention, health, in-game alerts, Discord enable/rate interval). The menu
clamps numeric values, writes through the file service, creates `diagnostics.yml.bak` and
reloads diagnostics. Webhook URLs and secrets are not editable in the menu.

## modules.yml

```yaml
modules:
  lazzpvp:
    enabled: true
  lazzchat:
    enabled: false
```

Persists module enable state. Missing descriptors/jars are handled on scan; remove stale
module jars and let the manager resync. Use commands for safe enable/disable.

## Module configuration

Modules place defaults under a top-level folder equal to their module id inside the jar.
On load they are extracted to `plugins/LazzEngine/modules/<id>/`; use
`FileServiceApi.getYaml("modules/<id>/config.yml").ensureDefaults()` or JSON equivalents.
See [File API](FILE_API.md) and [Language API](LANGUAGE_API.md).

## Security and production guard

- Never commit `diagnostics.yml` webhook URLs, tokens, database passwords or server
  credentials.
- Use environment variables for Discord webhooks (`webhook-env`).
- `production=true` in `core/version.txt` is a release packaging guard; setting it does
  not make a release candidate stable. RC4 remains a pre-release.
