# Troubleshooting

## Quick checks

```text
lazz modules health
lazz modules diagnose <id>
lazz modules reload-plan <id>
lazz diagnostics status
lazz diagnostics list ERROR
lazz diagnostics discord status
```

Review the server log and `plugins/LazzEngine/diagnostics/incidents/` for sanitized
details. Never paste real tokens, webhook URLs, passwords or private player data into an
issue report.

## Engine startup

### LazzEngine does not enable

- Confirm Java **21** is running the server.
- Confirm the jar is `LazzEngine-2.0.0-rc.4.jar` (not the API/sources/Javadoc artifact).
- Confirm only one LazzEngine plugin jar is in `plugins/`.
- Check for a `production` guard issue only when building from source, not when installing
  a published release jar.
- Read the full stack trace; service `@OnLoad`/`@OnEnable` failures are also reported to
  diagnostics when available.

### Command `/lazz` unknown

- The plugin did not enable or an older plugin jar is present.
- Confirm no duplicate `plugins/LazzEngine-*.jar`.
- Check `plugin.yml` command registration (Core jar includes it).

### Permission denied

- Operators have default permissions, but permission plugins may override them.
- `/lazz`/`/lm` need `lazzengine.modules` as the base node; module actions also require
  `module.<action>`.
- Diagnostics subcommands require `lazzengine.diagnostics.<permission>` in addition to
  the base command node.
- `lazzengine.diagnostics.notify` grants `view` as a child but does not replace the base
  `/lazz` command permission.

## Modules

### Module not discovered

- Jar must be a readable file in `plugins/LazzEngine/modules/`.
- The jar must contain exactly one root descriptor named `module-*.yml` (no nested path).
- Required descriptor fields: `id`, `name`, `main`, `package`, `version`.
- `id` must be lowercase `[a-z0-9][a-z0-9_-]{0,63}`.
- Main class must exist in the jar; `package` must be a valid package name.
- Run `lazz modules diagnose <id>` and check the descriptor/scan errors.

### Module is FAILED or blocked

- **Missing required plugin:** check `pluginDepends` (for example Vault, ShopGUIPlus,
  AdvancedEnchantments, RoseStacker). Install and enable the plugin, then reload.
- **Missing/disabled module dependency:** load/enable required modules first; check
  `dependencies` and versions with `lazz modules dependencies <id>`.
- **Version mismatch:** the dependency constraint is incompatible with the provider's
  descriptor version. Fix the jar/version; optional mismatches only warn.
- **Cycle/duplicate export:** inspect `lazz modules reload-plan` / `diagnose`. Only one
  active module may export a package.
- **Class/linkage error:** the jar may be compiled against a removed/legacy API, or it
  shades engine/Paper/API classes. Use the public API as `compileOnly`, do not shade it,
  and ensure module dependency API classes are present in the provider jar.

### VoxyHolograms or another RC3 module

A module compiled against `lazzengine-api:2.0.0-rc.3` loads on RC4 without recompilation.
If it fails, check the exact stack trace and whether the module shades engine/API classes
or depends on a plugin that is missing. The LazzEngine repository does not modify external
modules.

### Module update/reload fails

- `REJECTED`: invalid plan/artifact or quiesce timeout. Check `reload-plan` and active
  service leases (`lazz modules diagnose <id>`, `context.serviceLeases()`).
- `ROLLED_BACK`: new generation failed; previous jar was restored. Read the primary and
  rollback messages in diagnostics/logs.
- `ROLLBACK_FAILED`: backups or restoration failed. Affected modules are marked `FAILED`
  and typed services unavailable; restore a good jar/backup after inspecting the cause.
- On Windows, never overwrite the active `<id>.jar` in place. Use `<id>.jar.pending` or
  `lazz modules rollback`.

### Module code crashes after unload/reload

- Cancel repeating tasks in `onDisable` (`TaskServiceApi.cancel(name)`).
- Close raw threads, executors, HTTP clients and third-party libraries; register cleanup
  with `trackResource`, `trackExecutor`, `trackTask` and `registerListeners`.
- Do not retain static references to old module classes or Bukkit objects.
- `onDisable` exceptions are recorded as resource errors and still allow unload; check
  `diagnose`.

## SmartInventory

### "Bukkit inventory operations must run on the server thread"

All SmartInventory creation/rendering/handler mutations must run on the Paper main thread.
Move async result application through `TaskServiceApi.runSync` or
`runSyncLater`. Do not call `updateItems`/`refresh` from future completion threads.

### Menu does not update or flickers

- Use `inventory.advanced()` and `updateItems()` / `updateSlots { ... }`.
- Inspect `lastRefreshResult` and `refresh(IN_PLACE)` result `REOPEN_REQUIRED`.
- Page count, size or title changes may require a reopen (`AUTO`/`REOPEN`).
- Do not manually clear/normalize reserved footer slots.

## Language and files

### `§cMissing: <key>`

The language file or key was not found by LanguageService. Check:
- `plugins/LazzEngine/modules/<id>/messages/<lang>.json`;
- jar resource path `<id>/messages/<lang>.json`;
- key path and JSON nesting;
- module id and language code passed to `getMessage`;
- module translations were reloaded (`reloadModule` or module reopen).

### Config changes not visible

`FileObjectApi` caches loaded files. Call `reload()` after external edits, or save through
`set(...).save()`. `ensureDefaults()` does not overwrite existing values unless forced.
Language files require LanguageService reload/remount.

## Diagnostics

### No incidents appear

- `diagnostics.enabled` is true and severity is at/above automatic capture threshold.
- Automatic capture only covers LazzEngine-managed boundaries; report manual/raw
  thread/third-party exceptions via `context.diagnostics.error(...)`.
- Explicit module reports are accepted regardless of `capture.minimum-severity`.
- Check `lazz diagnostics list` without filters.

### Health is DEGRADED after resolving an incident

Administrative resolution does not change operational health. Health is reduced while
active incidents exist and is updated by lifecycle/health reports and active checks.

### Persistence missing after restart

JSONL writes are asynchronous and bounded. A normal shutdown flushes queued writes; a hard
crash can lose the most recent queued updates. Corrupt/partial lines are skipped safely.
Check `plugins/LazzEngine/diagnostics/incidents/` and file permissions.

### Incident details hide stack/causes

Grant `lazzengine.diagnostics.details`. `view` always requires `view`; details/stack and
cause output require the details permission. Export requires `export`.

### Discord does not send

- `diagnostics.discord.enabled: true` and destination `enabled: true`.
- Destination `webhook-env` points to an environment variable that exists in the server
  process (or `webhook-url` for local testing).
- Severity is in destination `severities` and module/service filters match.
- Check `lazz diagnostics discord status`: `UNCONFIGURED`, `RATE_LIMITED`,
  `CIRCUIT_OPEN`, `DEGRADED`, `READY`.
- HTTP 401/403/404 are permanent; 5xx/network retries stop and circuit breaker opens after
  consecutive failures. Local diagnostics keep working.
- Webhook URL must be a Discord webhook URL, not a channel link. No real webhook is
  required to use local diagnostics.

### Discord message not updating

Message updates require `diagnostics.discord.message-updates.enabled: true`, an interval
since the previous update, and a message id captured by the initial `?wait=true` response.
Deleted messages or missing permissions fall back to periodic summaries.

## Maven and module compilation

### HTTP 401 / Unauthorized

- Use GitHub username + token with `read:packages` (classic PAT may also need `repo` for
  private repository access).
- Configure credentials in `~/.gradle/gradle.properties` (`gpr.user`, `gpr.key`) or
  environment (`GITHUB_ACTOR`, `GITHUB_TOKEN`); never in a tracked file.
- Confirm the repository URL is `https://maven.pkg.github.com/lazzsch/LazzEngine`.
- For GitHub Packages, authentication is required even if the package becomes public.

### HTTP 403

The token lacks package read permission or package/repository access. Use a token with
`read:packages` and verify package access in GitHub settings.

### Dependency not resolving after publish

Run `./gradlew --refresh-dependencies`, check the exact version
`net.lazz:lazzengine-api:2.0.0-rc.4`, and verify your consumer is not using `mavenLocal()`
or a stale Gradle cache. Isolated cache example is documented in
[API PUBLISHING](API_PUBLISHING.md).

### Do not bundle the API

Use `compileOnly("net.lazz:lazzengine-api:2.0.0-rc.4")`. Shading/bundling the API or Paper
classes can cause classloader/linkage failures. The server provides the engine and API
at runtime.

## Reporting an issue

Open https://github.com/lazzsch/LazzEngine/issues with:

- LazzEngine version (for example `2.0.0-rc.4`);
- server implementation/version (Paper/Purpur) and Java version;
- module jars/versions;
- exact reproduction steps;
- sanitized logs, `lazz modules diagnose`, `lazz diagnostics view`, and relevant
  `lazz modules reload-plan` output.

Remove webhook URLs, tokens, passwords, connection strings, player IPs and private data
before posting. Sanitization is best-effort, so manually review pasted logs.
