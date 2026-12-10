# LazzEngine V2 - Phase 0 Audit

Date: 2026-12-02
Branch: `feature/lazzengine-v2`
Baseline: `:core:compileKotlin` **passed** (Gradle 9.4.1, Kotlin 2.3.20, JDK 21).

This audit was produced before any V2 code was written. Findings are split into
**proven** (observed in the current source) and **potential** (design risks that
need a test to become proven).

## 1. Current shape

- `Core` is a Paper `JavaPlugin`; `ServiceScanner` discovers `@Service` classes in the
  engine jar, sorts them with `@DependsOn`, and runs `@OnLoad/@OnEnable/@OnDisable`.
- `ModuleService` (manager) is a 1.7k-line god class holding maps for descriptors,
  files, modules, contexts, containers, class loaders, enabled flags and locks.
- A module is a jar with `module-<id>.yml`, an `AbstractModule` entry point, optional
  `@ModuleDepend/@ModuleSoftDepend`, `@ModuleAPI` services, `@UserData` providers and a
  command DSL.
- Each module gets a plain `URLClassLoader(url, plugin.classLoader)`.
- Module APIs are registered in the static `ModuleAPI` map by string name.
- Only `:core` is a Gradle project. `modules/*` are external jars with empty or
  standalone build files.
- There are **no automated tests** in the repository.

## 2. Proven problems

### P1 - Class identity / API sharing (critical)
`URLClassLoader(url, plugin.classLoader)` is parent-first. A module that packages its
own copy of another module's API (or Kotlin stdlib) will load **different `Class`
objects** for the same contract. `ModuleAPI.require(MoneyApi.KEY)` then fails with
`ClassCastException` even though the types look identical in source. There is no
declared public-package sharing, no duplicate-class detection and no rule preventing
accidental access to internal classes.

### P2 - Reflection caches retain module class loaders (critical leak)
- `ClassAccessor.classCache: ConcurrentHashMap<String, Class<*>?>` is a process-wide
  strong map. Every cached module class pins its loader forever, even after unload.
- `ReflectAPI.methodCache: ConcurrentHashMap<Class<*>, Map<String, List<Method>>>` does
  the same, and `Method` objects reference the declaring class and loader.
These caches are never cleared on module unload. This is a confirmed retention path,
not a hypothesis.

### P3 - Service lifecycle is name-based only (critical)
`ModuleAPI` stores `Any` by lowercase name and `ModuleServiceScanner.registeredApis` is
a static map. There is no owner version, generation, state, dependent tracking or
quiescence. Consumers can call a service while its owner is being unloaded, and the
`getDependents` implementation only looks at direct `depends` from `descriptions`.
There is no typed registry and no enforced public-interface boundary.

### P4 - Reload is not transactional (critical)
`reloadAsync` unloads and reloads a graph, but:
- there is no pre-validation of the replacement jar;
- there is no backup and no rollback;
- a failure after the unload leaves the server without the module family;
- concurrent reloads of different modules are only serialized per-module, so two
  graph reloads can interleave and unload each other's dependencies;
- there is no quiescence of in-flight service calls.
`backupRestore` exists but is unused.

### P5 - `loading` / `enabled` flags are not a lifecycle
State is inferred from `modules`, `enabled`, `loading` and `descriptions`. There is no
single authoritative state, no valid-transition check, no failure state and no
partial-initialization cleanup contract. `rollbackEnableFailure` does a partial
best-effort cleanup, but states remain ambiguous, and `disable()` returns early when
the module is not enabled without unloading its runtime.

### P6 - Listener/command/resource cleanup is split and incomplete
`AbstractModule` owns listeners; `ModuleContext` owns command registry and named
services; language/file caches are cleared separately. There is no per-module
`AutoCloseable` registry, so Bukkit tasks, executors, coroutines, HTTP clients,
websockets, `ThreadLocal` context class loaders and external library resources are not
released by the engine. A module that forgets one listener or task leaks its whole
loader.

### P7 - Global lifecycle locking is per module only
`withLock(id)` protects operations on one id. `disable` recursively disables
dependents while holding the parent lock; a concurrent `disable` of a dependent can
acquire locks in the opposite order. This is a real lock-order inversion risk.

### P8 - Blocking without timeout
`callSync` uses `CompletableFuture.join()` with no timeout. If the main thread is
waiting on an async module operation that itself waits for the main thread, the
server stalls. `userService.applyProviderToAll(...).join()` is also unbounded.

### P9 - Descriptor / versioning
`ModuleDescription` only carries unversioned module ids. There is no semantic version
constraint, no transitive dependency graph, no optional-vs-required version policy and
no compatibility verification before an update.

### P10 - Build/reproducibility
- `modules/*/build.gradle.kts` are empty (money/other) while settings only includes
  `:core`; example modules are not built or tested by CI.
- `paperVersion` is `1.21.10-R0.1-SNAPSHOT`, not `1.21.8` as requested. Paper 1.21.8
  support is a compatibility target, not the current compile target.
- `libs/core-lib.jar` is committed/generated and can drift from source.
- No test dependency, no test source set, no CI workflow.

### P11 - Miscellaneous
- `moduleLocks` never removes entries for deleted modules (small unbounded map).
- `ModuleAPI._manager` and static registries are never reset on plugin disable.
- `ServiceScanner` uses one fixed constructor and does not resolve `Provider<T>`.
- `ModuleDependencyInjector` resolves dependency services only through
  `namedServices` (string APIs), not by type, and does not support `Provider<T>`.
- `ClassAccessor.getClass` keyed by `classLoader.hashCode()` can collide across
  loaders (and uses the bootstrap loader in the no-loader overload).
- Descriptor/annotation disagreement is resolved by overwriting the descriptor after
  loading, so `resolveLoadOrder()` before load can use YAML deps while enable uses
  annotations. This can produce inconsistent order.
- Error handling frequently uses `printStackTrace()` and `runCatching` that discards
  the cause; failures do not reach a health/diagnostic surface.

## 3. Potential risks (need tests)

- Old `URLClassLoader`s may still be retained by Bukkit's `HandlerList`, CommandAPI's
  static registry, `UserDataProviderRegistry`, language/file caches, scheduled tasks
  or third-party libraries after unload. The engine-side caches are fixed in V2; the
  rest must be verified with heap/weak-reference tests.
- `moduleExecutor` async work can outlive an unload and touch closed loaders.
- `CommandAPI.unregister` is skipped entirely when `plugin.state == STOPPING`, which
  can leave commands registered during a soft reload path.
- Kotlin coroutines launched by modules have no engine-owned scope; a cancelled module
  can keep dispatching.
- Third-party libraries may spawn non-daemon threads or static singletons.
- `Class.forName(..., true, loader)` in scanners initializes classes during scanning;
  a static initializer that touches Bukkit state can fail or leak during validation.
- Paper API is parent-first through the plugin loader; a module that shades Paper API
  will get a different identity and fail at runtime.
- The plugin's `softdepend` list is fixed; a module requiring a plugin not listed may
  still be loaded after that plugin depending on server load order.

## 4. V2 decisions (summary)

1. **Typed service registry** keyed by `Class<?>` with owner, version, generation,
   state, dependent enforcement and quiescence leases.
2. **Declared package sharing**: modules export packages (`exports:`), consumers
   delegate exactly those packages to the owner loader. Private packages are
   child-first. No global API loader.
3. **Pure dependency graph** with required/optional/transitive edges, version
   constraints, cycle detection and topological load/unload order.
4. **Explicit lifecycle state machine** with valid transitions and failure state.
5. **Resource registry** per module, reverse-order close, idempotent, exception-safe.
6. **Transactional SAFE reload**: validate, plan, quiesce, backup, unload reverse
   order, swap, load/enable forward order, verify, restore snapshots, rollback on
   failure. `ISOLATED` only when the graph proves no active dependents.
7. **No LIVE_SWAP in this pass**: it requires a stable API loader generation and
   indirect references. It is documented and left as an explicit non-goal rather than
   shipped unsafely.
8. **Weak/scoped caches** for reflection data; no engine cache may pin a loader.
9. **Diagnostics first**: every operation records state, last error, generation and a
   bounded reload history.

## 5. Compatibility with the request

- The engine remains generic: no `LazzPvP`/`LazzChat`/`LazzNPC` types in `core`.
- `ModuleAPI` and `ModuleCallable` stay as deprecated compatibility bridges.
- Paper 1.21.10 is the compile target; both 1.21.8 and 1.21.10 were booted in isolated
  integration environments. This is runtime-verified, but no real-player load was tested.

## 6. Runtime validation findings (2026-12-03)

The isolated Paper environment exposed issues that unit tests could not:

### Proven during integration

- **CommandAPI 11.2.0 was incompatible with Paper 1.21.10.** `CommandAPI.onLoad` failed
  with `VerifyError` in `PaperNMS_1_21_R6` (`CloseableResourceManager` not assignable to
  `MultiPackResourceManager`). Upgraded to **12.1.0**; both 1.21.8 and 1.21.10 load.
- **`ReentrantLock` reload guard was released on the wrong thread.** Acquired on the
  command thread and released on the module executor, producing
  `IllegalMonitorStateException`. Replaced with `Semaphore(1)`.
- **Post-update plan was computed after unload.** The active set was empty, so only the
  target was loaded and verification failed with all dependents `notLoaded`. The plan
  now uses the captured pre-unload `loadedBefore`/`enabledBefore` sets.
- **Holding the lifecycle lock while enabling on main deadlocked.** The reload thread
  held the lock and waited for the main thread, while main-thread enable tried to acquire
  the same lock. The lock is no longer held across the transaction; reload is serialized
  by the semaphore + reload-thread guard.
- **Shutdown persisted `enabled: false`.** Recursive `disable` used default
  `shutdown=false`, so dependents wrote config during shutdown/reload. `shutdown` and
  `saveModuleFiles` now propagate recursively; unload during shutdown preserves config.
- **Large idle thread pool.** `AsyncTaskManager` used `availableProcessors * 2` as the
  scheduled core pool; periodic re-execution created many workers (observed 69 -> 103
  total threads over 10 reloads). Bounded to 2-4 threads; live cycles are stable at
  51-55.
- **Unload was not idempotent during shutdown**, producing duplicate unload logs for the
  same modules. Added an UNLOADED early return.
- **`onDisable` exceptions were swallowed.** The module was unloaded and its failure
  cleared, with no diagnostic. V2 now records `Last resource error` in diagnostics and
  still unloads the runtime so a broken version can be updated away; reload no longer
  dead-ends on a module whose `onDisable` throws.
- **CommandAPI triggers a Paper datapack reload on register/unregister.** Per-module
  calls produced ~4 reloads and ~4.1 s per transaction. Batching removal/enable reduced
  it to ~2.9 s (two datapack reload phases).

### Validated as stable

- 100/100 successful live reloads on Paper 1.21.10.
- After diagnostic GC at every 10-cycle checkpoint, `VM.classloader_stats` remained at
  10 `ModuleClassLoader` rows; no growth across 100 cycles.
- Heap after GC ~230 MB; metaspace 134 -> 137 MB; threads 51-55.
- LazzChat generation remained 1 while LazzPvP reached generation 2.
- Probe state counter restored after reload.
- Corrupted/incompatible/onLoad/onEnable failures left the JAR hash unchanged; rollback
  restored real bytes, not a stale file reference.
- Quiesce timeout rejected a reload while a lease was held.
- Concurrent reload request was rejected as already processing.
- Optional dependency absent: module enabled with `pvpPresent=false`; missing required
  dependency: server stayed up, dependents reported `FAILED`.

### API artifact and lifecycle follow-up (2026-12-03)

- Added independent `:api` (`lazzengine-api.jar`) with zero `net.lazz.core.*` entries and
  no dependency on the Core. Native services remain in the Core and keep their lifecycle.
- An API-only sample compiled against `lazzengine-api.jar` booted on Paper 1.21.10,
  resolved typed and native services, registered commands, and survived a hot reload.
- Constructor injection was fixed for API `ModuleContext`/`LazzEngine`; API annotations,
  typed API providers and parent-first `net.lazz.api.*` loading are honored.
- `STRICT` state export failure aborts before unload and is recorded as `FAILED`;
  `BEST_EFFORT` export failure logs and continues. Snapshot IDs prevent duplicate restore.
  A `STRICT` restore failure rolls back to the previous jar (`ROLLED_BACK`) and restores
  the snapshot once on the restored generation.
- Activity reload with force-loaded chunks and tagged entities: unload released the
  tracked resource (entities + chunk tickets); the command surface was re-registered.
- Module-owned persistence: commit, idempotent merge, failed-transaction rollback, and
  reload verification without replaying transactions.
- Rollback failure was reproduced by corrupting the captured backup: outcome
  `ROLLBACK_FAILED`, server responsive, affected modules marked `FAILED`.

### Diagnostics integration (2026-12-10)

- Diagnostics was added as a native `@Service`, not a separate plugin; native services
  remain in `net.lazz.core.services`.
- Logging was extended additively: `ModuleLogger.error(msg, throwable)` routes through the
  logger but creates one module-owned incident when a throwable is supplied.
- Automatic capture was attached to module/service lifecycle, managed commands, managed
  tasks, event listeners, SmartInventory providers and module logger errors. Original
  exceptions are still propagated; diagnostics only observes.
- Module-scheduled tasks use a per-module `TaskServiceApi` adapter so ownership is known
  without package-name guessing. A marker prevents a duplicate generic `TaskService`
  incident for the same failure.
- Incident grouping produced one incident for a 100-repeat burst; persistence survived a
  restart and replayed/resumed occurrences.
- Discord delivery was validated against a local HTTP mock: duplicate recurrence did not
  issue another request, and a manual test produced one.
- An RC.3-compiled consumer loaded and ran unchanged on the RC.4 Core.
- Diagnostics uses dedicated daemon threads; no HTTP, disk write or health check runs on
  the main thread. The diagnostics service has fallbacks for config, persistence,
  notifications and health-monitor failures.

### Remaining limitations

- No real players or production worlds.
- **1000/1000 live reloads completed** on Paper 1.21.10 with 0 ERROR lines. After
  diagnostic GC at every 100-cycle checkpoint: 9 `ModuleClassLoader` rows, heap 238 MB,
  metaspace 137 MB, loaded classes 29,521 and 55 threads remained stable.
- Rollback failure was reproduced with a corrupted backup; an OS-locked/immutable file
  failure was not reproduced.
- 2.9 s reload is dominated by two CommandAPI datapack reloads, not the planner.
