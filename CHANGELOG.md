# Changelog

## v2.0.0-rc.7 - Persistence startup race fix

### Fixed

- Initialize diagnostics persistence state before starting its writer thread. This prevents
  an early thread exit that could drop queued incident records during startup/shutdown.
- RC.7 includes the Gradle cleanup and independent API distribution preparation from RC.6.

### Compatibility

- No public API contracts changed from RC.6.

## v2.0.0-rc.6 - Independent module build cleanup

### Changed

- The root Gradle build now configures only `:core` and `:api`; external modules remain
  independent builds and no longer participate in legacy root module generation or version
  bump tasks.
- Removed machine-specific output paths and made local server deployment an explicit task.
- Kept `coreLibJar` as an opt-in compatibility artifact for existing examples and integration
  fixtures. Public API contracts are unchanged and are versioned from `core/version.txt`.

## v2.0.0-rc.5 - Public module menu button API

### Added

- Public `net.lazz.api.module.ModuleMenuButton` contract and
  `ModuleContext.registerMenuButton(button)`, backed by the Core registry. Modules can
  show a button on their own page in `/lm` and open their own menu from it.
- `AbstractModule.registerMenuButton(button)` convenience method.
- API bridge and lifecycle tracking: registrations are removed on disable/unload or via
  the returned `AutoCloseable`, and open module menus refresh when buttons change.
- Unit coverage for the API menu-button adapter, slot deduplication and removal.

### Fixed

- Legacy and API module buttons using slot `12` are rendered again in the module detail
  menu; the built-in diagnostics action moved to slot `13`, and reserved slots are
  filtered safely.

## v2.0.0-rc.4 - Native diagnostics, incident management and Discord alerts

### Added

- Native `DiagnosticsService` with public `net.lazz.api.diagnostics.DiagnosticsApi`.
- Incident model with severity (`DEBUG`, `INFO`, `WARNING`, `ERROR`, `CRITICAL`),
  administrative status (`OPEN`, `ACKNOWLEDGED`, `INVESTIGATING`, `RESOLVED`,
  `SUPPRESSED`), occurrences, first/last seen, server identity, module/service/operation,
  sanitized exception details, cause chain, attributes and notification state.
- Fingerprint grouping with UUID/id/timestamp/number normalization; repeated errors
  increment occurrences instead of creating duplicates or Discord spam.
- Automatic capture for module lifecycle, native service lifecycle, managed commands,
  managed tasks, managed events, SmartInventory providers and module logger errors.
  Module-scheduled tasks are attributed through a per-module `TaskServiceApi` adapter.
- JSONL persistence with async bounded writes, schema version, daily segments, retention,
  corrupt-line recovery, final flush and restart replay.
- Sanitization for webhooks, tokens, passwords, Authorization headers, connection strings,
  emails, IPs and local user paths; secondary sanitization before Discord delivery.
- Health states (`HEALTHY`, `DEGRADED`, `UNHEALTHY`, `FAILED`, `STARTING`, `STOPPING`,
  `DISABLED`, `UNKNOWN`), passive incident pressure, owner health reports and active
  off-thread checks with timeout, interval and concurrency control.
- Module-scoped `context.diagnostics`; health checks are tracked as module resources and
  removed on unload.
- Optional Discord webhook provider with multiple destinations, severity/module/service
  routing, per-destination rate limits, bounded queue, retries, HTTP 429 support,
  circuit breaker and `allowed_mentions` safety.
- Statistics, sanitized report export, public diagnostic events, `Diagnostics & Alerts`
  menu button, module health indicators and a diagnostics centre with severity/status
  filters and incident actions.
- `/lazz diagnostics status|list|view|acknowledge|investigate|resolve|suppress|reopen|export|discord|reload|menu`.
- New permissions `lazzengine.diagnostics.*`.

### Refinements for local homologation

- Main menu diagnostics indicator now shows engine state, active/critical/error/warning
  counts, degraded modules, unavailable services, server identity and the latest incident;
  it updates in place through the RC.3 dynamic SmartInventory path.
- Added optional in-game alerts: chat, action bar, sound, minimum severity, per-player
  cooldown and login summaries, restricted by `lazzengine.diagnostics.notify`. Chat lines
  are clickable to incident details.
- Added a diagnostics settings menu for non-secret capture, severity, grouping, retention,
  health, in-game and Discord options, with validation, clamping, backup and hot reload.
- Discord message updates: create with `wait=true`, store incident/destination/message id,
  PATCH occurrence/status changes at a configurable interval, fall back to summaries.
- Server identity is shown in the main indicator, details, exports and Discord embeds;
  stable id/name/network/environment/region/instance are distinct.
- Expanded sanitization for URL credentials, query secrets, JWT, AWS keys, common API
  tokens and private-key blocks.
- Added load tests for 10k retained incidents, 100k occurrences, concurrent modules,
  queue saturation, administrative queries, repository write/replay and disk growth.
- Improved repeated-occurrence performance by skipping stack re-sanitization and
  coalescing menu refreshes.

### Compatibility and publication

- Additive RC.4 API. A consumer compiled against `lazzengine-api:2.0.0-rc.3` loads and
  runs on the RC.4 Core without recompilation (validated with the isolated Paper harness).
- Existing SmartInventory, ModuleContext, Language, Log, File, Task, module-management
  and public API contracts remain in place.
- `production` guard value is required for official packaging and was preserved.
- Published as GitHub pre-release `v2.0.0-rc.4`
  (https://github.com/lazzsch/LazzEngine/releases/tag/v2.0.0-rc.4) from commit
  `e58e9384f592305ca1319a7b308426aab5a737b5`.
- Published `net.lazz:lazzengine-api:2.0.0-rc.4` to GitHub Packages; the publish workflow
  verified the published files and an independent remote consumer.
- Official README, Portuguese README and the expanded developer documentation set were
  added for RC4.

## v2.0.0-rc.3 - Dynamic SmartInventory rendering (release candidate)

- Confirmed RC.2 flicker came from `refresh()` recreating Bukkit inventories and calling
  `Player.openInventory()` for an already-open view.
- Added the binary-compatible `SmartInventoryAdvancedApi` with in-place refresh modes,
  batched slot updates, handler management, keyed interactive providers, reserved close
  control access, and per-module/per-player screen navigation sessions.
- Compatible refreshes retain the open Inventory and holder and set only slots whose
  ItemStacks changed. Routine refresh no longer calls `Player.updateInventory()`.
- Added drag/shift-click protection, server-thread checks, bounded session history, tests,
  API usage docs and a VoxyHolograms workaround migration guide.
- Fixed the official ShadowJar output destination and generated the public Kotlin API's
  Javadoc artifact with Dokka. The Core build gate remains enabled for release packaging.
- This remains a pre-release and is not approved as a stable production release. See
  `docs/RC3_RELEASE.md` and `docs/SMART_INVENTORY.md` for release-build policy, exact
  scope and limitations.

## v2.0.0-rc.2 - Public API distribution

- Configured `:api` as the sole Maven publication (`net.lazz:lazzengine-api`) with
  binary, sources, Javadoc, POM and Gradle module metadata; Core and external module APIs
  are not part of this publication.
- The API version now comes from `core/version.txt`, keeping the Core and API versions
  aligned while preserving `production=false`.
- Added guarded GitHub Packages publishing with immutable-version checks and a tag/manual
  GitHub Actions workflow. Manual RC.2 publication verifies source parity with the
  existing `v2.0.0-rc.2` tag.
- Added independent Gradle consumer instructions, credential setup, and stable/RC version
  selection guidance.

## v2.0.0 - LazzEngine V2 modular runtime

### Public API artifact

- Added independent `:api` Gradle module and `libs/lazzengine-api.jar`
  (`net.lazz:lazzengine-api:2.0.0-rc.1`).
- API contains module lifecycle, command DSL, annotations, typed API keys, state policy,
  `Provider`, and public contracts for the native services. It contains **no**
  `net.lazz.core.*` implementation classes and does not depend on the Core.
- Core implements the contracts; native services (database, file, geo, language, log,
  module, restart, smartinventory, task, user) remain in the Core and keep their lifecycle.
- Added `LazzEngine`, `ModuleContext`, `AbstractModule`, command adapters, service
  adapters and an API module bridge so a module built only against `lazzengine-api` loads,
  registers commands/listeners/resources and participates in hot reload.
- `core-lib.jar` remains as a legacy artifact and now embeds the API classes for
  compatibility.
- Added `examples/lazz-api-sample`, compiled exclusively against `lazzengine-api.jar`,
  exercising typed services, native `FileServiceApi`/`TaskServiceApi`/`UserServiceApi`,
  commands and state restore on Paper.
- Added explicit state policies `STRICT` / `BEST_EFFORT`, snapshot IDs, and duplicate
  snapshot-application protection.

### Runtime hardening (2026-12-03)

- Upgraded CommandAPI to **12.1.0**. CommandAPI 11.2.0 fails on Paper 1.21.10 with a
  `VerifyError` in `PaperNMS_1_21_R6`.
- Added isolated Paper 1.21.8/1.21.10 integration harness under `integration/` and a
  non-production `:core:integrationTestJar` task; the `production=false` guard on
  `build`/`jar`/`shadowJar` is unchanged.
- Fixed reload/update state planning: the post-swap plan now uses the pre-unload active
  set, so dependents are reloaded instead of collapsing to the target only.
- Replaced the reload `ReentrantLock` with a `Semaphore(1)` (acquire/release may occur on
  different threads) and removed the lifecycle lock from the whole reload transaction to
  avoid a main-thread/async deadlock.
- Added `ThreadLocal` reload-main context so batched main-thread enable/state restore is
  allowed while unrelated main-thread lifecycle commands remain rejected.
- Batched command removal and module enable to reduce CommandAPI/Paper datapack reloads
  from one per module to one per phase; live reload average improved from ~4.1 s to
  ~2.9 s for 7 modules.
- Preserved module enable state on plugin shutdown and propagated `shutdown` /
  `saveModuleFiles` to recursively disabled dependents (previously `modules.yml` could
  flip to `enabled: false`).
- Reduced `AsyncTaskManager` default pool size. `availableProcessors * 2` made
  `ScheduledThreadPoolExecutor` create dozens of idle workers as periodic tasks
  re-executed.
- Marshalled `StatefulModule.restoreState` to the main thread with timeout.
- Made unload idempotent so shutdown does not log/unload the same graph twice.
- `onDisable` exceptions are now recorded as a module resource error and no longer hide
  the failure; the runtime is still unloaded so a broken version can be updated away.
- `enableAll` skips modules that failed to load instead of logging misleading
  "Not found" errors.
- Validated real rollback bytes by SHA-256 before/after corrupted, incompatible,
  onLoad-failing and onEnable-failing updates.
- Reproduced a rollback failure by corrupting the captured backup during an
  onEnable-failing update: outcome `ROLLBACK_FAILED`, server stayed responsive, and
  affected modules were marked `FAILED` instead of silently appearing healthy.
- Added an activity reload scenario (force-loaded chunks, tagged entities, command
  re-registration). Unload closes the tracked activity resource, removes the entities
  and releases the chunk tickets; the reloaded module recreates them.
- Added a module-owned H2 persistence demo: commit, idempotent merge, failed-transaction
  rollback, and reload verification without replaying transactions.
- Runtime-validated `STRICT` / `BEST_EFFORT` state policies: `STRICT` export failure
  aborts before unload and is recorded as `FAILED`; `STRICT` restore failure triggers a
  successful rollback (`ROLLED_BACK`) with the previous jar and a single state restore;
  `BEST_EFFORT` logs and continues.
- Bumped the Core version to `2.0.0-rc.1` (still `production=false`).
- 100 live hot-reload cycles: 100/100 success, class loader count stable at 10 rows after
  diagnostic GC, heap ~230 MB, metaspace ~137 MB, threads 51-55.
- 1000 live hot-reload cycles: 1000/1000 success, 0 Paper ERROR lines, 9
  `ModuleClassLoader` rows after diagnostic GC, heap 238 MB, metaspace 137 MB,
  loaded classes 29,521, threads 55.

### Added

- Typed service registry with owner, version, load generation, state, dependent
  enforcement and cooperative quiescence leases.
- `ModuleApiProvider<T>` integration: `@ModuleAPI` services register their public
  contract by `Class<?>` automatically.
- Explicit dependency graph: required/optional/transitive edges, semver ranges, cycle
  detection, duplicate-export detection, topological load/unload order.
- Reload strategies `SAFE` and `ISOLATED`; `ISOLATED` is rejected when any dependent
  exists.
- Lifecycle state machine with `DISCOVERED ... FAILED` and valid-transition guards.
- `ModuleResourceRegistry` per module, reverse close, idempotent, exception-isolated.
- Engine-owned listeners/tasks/executors: `AbstractModule.registerListeners`,
  `trackTask`, `trackExecutor`, `trackResource`.
- Transactional reload: validation, backups, state snapshots, quiesce, unload reverse
  order, load/enable forward order, verification, automatic rollback.
- Update path with pending jar (`<id>.jar.pending`), exported API removal check and
  best-effort binary compatibility check.
- Manual rollback command using the latest backup.
- Per-module `ModuleClassLoader` with explicit exported-package delegation, child-first
  private classes, parent-first platform namespaces and duplicate-export rejection.
- Weak/scoped reflection caches (`ClassValue`, loader-owned class cache).
- Zip-slip/zip-bomb protection for resource extraction.
- Admin commands: `/lazz modules list|info|load|unload|reload|update|rollback|dependencies|diagnose|reload-plan|health`.
  `/lm` remains as an alias.
- Diagnostics and health reports (state, generation, services, resources, loader,
  backups, reload history).
- Example modules: `lazz-pvp-api`, `lazz-pvp`, `lazz-combat`, `lazz-ranking`,
  `lazz-arena`, `lazz-chat`.
- 55 automated tests, including a real compiled-jar class identity test, 100/1000 loader
  cycles, WeakReference GC probe and an API compatibility checker.
- Documentation set: architecture, class loaders, hot reload, module development,
  migration, audit, test report, benchmarks, roadmap.

### Changed

- One global reentrant lifecycle lock replaces per-module locks (removes lock-order
  inversion).
- `callSync` has a timeout and fails instead of blocking forever.
- Descriptor parsing reads version-aware dependencies and exports using a safe YAML
  constructor.
- Module annotations are merged into the descriptor at scan time, so load order can use
  `@ModuleDepend` before the module is instantiated.
- Services are unregistered on disable/unload; typed and legacy registries are cleared.
- `ServiceRegistry` is thread-safe.
- Descendants and unload order are graph-based.
- Unloaded modules remain discoverable (state `UNLOADED`) instead of disappearing from
  the module list.

### Deprecated

- String-based `ModuleAPI.call` / `callAs` and `ModuleCallable` remain for compatibility.
  New code should use typed contracts.

### Fixed

- Reflection caches no longer pin module class loaders.
- Duplicate exported packages are rejected.
- Concurrent reload/update requests are rejected instead of interleaving.
- Main-thread commands are rejected during a reload instead of risking a deadlock.
- Partial enable failures clear named/typed services and runtime resources.
- Listener unregistration no longer depends only on module discipline.
- Cooldown cleanup no longer clears unrelated commands by prefix.
- Path traversal and zip-bomb attempts during resource extraction are blocked.

### Not included

- LIVE_SWAP.
- Paper integration tests and TPS/MSPT benchmarks.
- Database-aware rollback.

## Pre-V2

The pre-V2 history is preserved in git. This file had no versioned entries before V2.
