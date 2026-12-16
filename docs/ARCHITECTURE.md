# LazzEngine V2 Architecture

## 1. Goals

LazzEngine is a modular runtime for Paper. V2 keeps the original module-jar model and
adds the pieces required for safe hot updates: typed services, explicit API sharing,
a dependency graph, a lifecycle state machine, resource ownership and transactional
reload/rollback.

The `core` project is generic. It contains no LazzPvP, LazzChat or LazzNPC types.

```mermaid
flowchart TB
    Server[Paper 1.21.x] --> Core[LazzEngine Core]
    Core --> Registry[Core ServiceRegistry]
    Core --> ModuleRuntime[Module Runtime]
    ModuleRuntime --> Graph[Dependency Graph]
    ModuleRuntime --> Lifecycle[Lifecycle State Machine]
    ModuleRuntime --> Typed[Typed Service Registry]
    ModuleRuntime --> Shared[Shared API Registry]
    ModuleRuntime --> Resources[Resource Registry]
    ModuleRuntime --> Reload[Reload / Rollback Engine]
    ModuleRuntime --> CL1[ModuleClassLoader A]
    ModuleRuntime --> CL2[ModuleClassLoader B]
    CL1 --> A[A Module jar]
    CL2 --> B[B Module jar]
    B -. delegates exported API package .-> CL1
```

## 1.1 Public API boundaries and native services

```mermaid
flowchart TB
    Paper["Minecraft / Paper / Purpur"] --> Core["LazzEngine Core plugin"]
    Core --> Bootstrap["Bootstrap + ServiceScanner"]
    Bootstrap --> Native["Native Services: database, diagnostics, file, geo, language, log, module, restart, smartinventory, task, user"]
    Core --> Runtime["Module Runtime"]
    Runtime --> Loaders["ModuleClassLoader per module"]
    Runtime --> Registry["Typed Service Registry + Shared API Registry"]
    Loaders --> Modules["External module jars"]
    Modules -. compileOnly .-> API["lazzengine-api (net.lazz.api.*)"]
    Core -. implements .-> API
    Native --> Admin["Commands + SmartInventory administrative menus"]
    Runtime --> Admin
```

- `:api` has no dependency on `:core`.
- External modules compile against `:api` only; Core implementation classes are not a
  public contract.
- Native service implementations stay inside the Core and are supplied by the plugin at
  runtime.
- `ModuleClassLoader` delegates exported API packages to the owning module loader and
  keeps private packages isolated.
- Administrative interfaces (commands, menus, diagnostics) use the same Core services and
  lifecycle rules as modules.

## 2. Package map

| Area | Package |
|---|---|
| Engine lifecycle | `net.lazz.core` |
| Public contracts | `net.lazz.api` (`:api` module / `lazzengine-api.jar`) |
| Core DI | `net.lazz.core.registry`, `net.lazz.core.injector` |
| Module manager | `net.lazz.core.services.module` |
| V2 runtime primitives | `net.lazz.core.services.module.runtime` |
| Module descriptor/model | `net.lazz.core.services.module.model` |
| Commands / menus | `net.lazz.core.services.module.command`, `.menu` |
| Reflection | `net.lazz.core.reflection` |

Native services (`database`, `diagnostics`, `file`, `geo`, `language`, `log`, `module`,
`restart`, `smartinventory`, `task`, `user`) remain inside `net.lazz.core.services`. The
API module contains only their public contracts, the module lifecycle contracts and
SmartInventory/Diagnostics contracts; it has no dependency on the Core implementation.

## 3. Module model

A module is a jar with `module-<id>.yml`:

```yaml
id: lazzcombat
name: LazzCombat
main: net.lazz.examples.combat.LazzCombatModule
package: net.lazz.examples.combat
version: 1.0.0
exports:
  - net.lazz.examples.pvp.api
dependencies:
  - name: lazzpvp
    version: ">=1.0.0 <2.0.0"
    required: true
```

Legacy `depends` / `softDepends` and `@ModuleDepend` / `@ModuleSoftDepend` still work.
They become unconstrained `DependencyRequirement`s. A version-aware `dependencies`
entry wins when both forms name the same module.

## 4. Runtime components

### ModuleDependencyGraph
Pure Kotlin, no Bukkit or loader references. It provides validation (missing,
optional, version, cycles, duplicate exports), topological load order, transitive
dependency/dependent queries and SAFE/ISOLATED reload plans.

```mermaid
flowchart LR
    Engine[LazzEngine] --> PvP[LazzPvP 2.0.0]
    PvP --> Combat[LazzCombat]
    PvP --> Ranking[LazzRanking]
    PvP --> Arena[LazzArena]
    Combat --> Ranking
    Engine --> Chat[LazzChat independent]
    Ranking -. optional .-> Chat
```

In this example a SAFE reload of LazzPvP affects LazzPvP, LazzCombat, LazzRanking and
LazzArena. LazzChat is not in the affected set.

### ModuleLifecycle
One authoritative state per module:

```mermaid
stateDiagram-v2
    [*] --> DISCOVERED
    DISCOVERED --> VALIDATING
    VALIDATING --> LOADING
    LOADING --> LOADED
    LOADED --> ENABLING
    ENABLING --> ENABLED
    ENABLED --> QUIESCING
    QUIESCING --> DISABLING
    DISABLING --> DISABLED
    DISABLED --> ENABLING
    DISABLED --> UNLOADING
    LOADED --> UNLOADING
    UNLOADING --> UNLOADED
    UNLOADED --> VALIDATING
    VALIDATING --> FAILED
    LOADING --> FAILED
    ENABLING --> FAILED
    ENABLED --> FAILED
    DISABLING --> FAILED
    UNLOADING --> FAILED
    FAILED --> UNLOADING
```

Invalid transitions throw `InvalidModuleTransitionException`; the manager uses
`tryTransition` where it must report a failure instead. A `FAILED` module keeps its
last error in `ModuleLifecycleSnapshot`.

### Typed service registry
`ModuleServiceRegistry` keys contracts by `Class<?>`. A record stores owner, version,
generation, state and active lease count. Optional provider interfaces
`ModuleApiProvider<T>` register their `apiKey.type` automatically.

```mermaid
sequenceDiagram
    participant P as Provider module
    participant R as ModuleServiceRegistry
    participant C as Consumer module
    P->>R: register(PvpApi::class, impl, owner, version, generation)
    C->>R: require(PvpApi::class, consumer)
    R->>R: check state == AVAILABLE
    R->>R: check dependencyCheck(consumer, owner)
    R-->>C: typed implementation
    C->>R: withLease(...) { call }
    Note over R: reload calls quiesce(owner, timeout)
    R-->>R: wait activeLeases == 0
```

`require` fails during QUIESCING/UNAVAILABLE. `withLease` bounds a call so a reload can
wait for it. Direct calls made outside a lease are still blocked from *starting* during
quiescence, but cannot be awaited; this is documented in `MODULE_DEVELOPMENT.md`.

### Shared API registry / class loaders
See `CLASSLOADER_ARCHITECTURE.md`. In short: a module declares exported packages; a
consumer delegates exactly those packages to the owner loader. Private packages stay
child-first. No global API loader exists.

### Resource registry
Every module has `ModuleResourceRegistry`. It closes in reverse registration order,
exactly once, and isolates failures. `AbstractModule` registers listeners and exposes
`trackTask`, `trackExecutor` and `trackResource`.

### Reload / rollback engine
See `HOT_RELOAD.md`.

## 4.1 Startup, administration and unload flow

1. `Core.onLoad` bootstraps FileService/LogService, loads `config.yml`, `database.yml`,
   `restart.yml` and `diagnostics.yml`, initializes CommandAPI and scans `@Service`
   classes.
2. `@OnLoad` hooks run; `@OnEnable` starts native services. `ModuleService` scans jars,
   validates descriptors, resolves the dependency graph and loads modules in dependency
   order.
3. Modules receive `ModuleContext` and injectable public contracts. `onLoad`/`onEnable`
   run on the Paper main thread; commands, listeners, resources and typed services are
   registered.
4. Administrative commands/menus query live Core services (`ModuleService`,
   `DiagnosticsService`, service log channels, task/restart menus). Diagnostics menus and
   the main-menu indicator update in place through SmartInventory sync channels.
5. `onDisable` disables modules with dependents first, calls `onDisable`, closes tracked
   resources, removes commands/shared APIs and closes class loaders. Native services shut
   down in reverse dependency order; diagnostics flushes queued JSONL writes within its
   time budget.

See [Module Lifecycle](MODULE_LIFECYCLE.md), [Hot Reload](HOT_RELOAD.md) and
[Diagnostics](DIAGNOSTICS.md).

## 5. Concurrency model

- A reentrant lifecycle lock serializes individual load/enable/disable/unload
  transitions. It is **not** held across the whole reload transaction, because the
  transaction must marshal callbacks to the Paper main thread; holding it there caused a
  real main-thread/async deadlock in early V2 validation.
- `reloadGuard` is a `Semaphore(1)` (not a `ReentrantLock`) because a reload may be
  acquired on the command thread and released on the module executor thread.
- `reloadThread` rejects lifecycle mutations from other threads while a reload is
  active. A `ThreadLocal` marks main-thread work that is part of the active reload
  (batched module enable/state restore), so that work is allowed without opening the door
  to unrelated main-thread commands.
- `callSync` has a configurable timeout (`module-main-thread-timeout-ms`, default 30000)
  and fails instead of waiting forever.
- Module I/O (jar inspection, planning, backups) runs on the module executor; Bukkit
  lifecycle callbacks run on the main thread.
- Command removal and module enable are batched into one main-thread pass to avoid one
  CommandAPI datapack reload per module.
- `AsyncTaskManager` uses a small bounded scheduler pool. The old default
  (`availableProcessors * 2`) made `ScheduledThreadPoolExecutor` create a large number of
  idle workers as periodic tasks re-executed.

## 6. Memory rules

1. No engine-global cache stores a module `Class` or `ClassLoader`.
2. `ClassAccessor` caches module classes only inside the `ModuleClassLoader`
   (`cachedClass`), cleared on close. The engine-wide cache holds only engine classes.
3. `ReflectAPI` uses `ClassValue`, which does not pin a class or loader.
4. `SharedApiRegistry` removes a module's package ownership before closing its loader.
5. Typed and named services are unregistered on disable/unload.
6. Listeners, commands, tasks and tracked resources are released.
7. `unloadModule` closes the loader after all references are removed.

## 7. Known limits

- The JVM unloads classes only when no strong reference remains. Engine caches are
  fixed; third-party libraries can still retain module classes.
- Paper's class loader is the parent for API/platform packages; a module that shades
  Paper or the engine will not get a separate copy (this is intentional).
- LIVE_SWAP is not implemented. SAFE covers the supported behavior.
- Full end-to-end hot reload needs a real Paper server; the pure planner, loader
  identity, backups and 100/1000-cycle loader churn are covered by tests.
