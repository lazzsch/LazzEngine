# Module Lifecycle

LazzEngine models module state with an explicit state machine. State is not inferred from
multiple maps; every module has one `ModuleLifecycle` with a state, generation, last error,
load time and bounded transition history.

## States

| State | Meaning |
|---|---|
| `DISCOVERED` | Module jar/descriptor found |
| `VALIDATING` | Descriptor, dependencies and artifact checks |
| `LOADING` | Loader creation, injection and `onLoad` |
| `LOADED` | Class loaded, runtime not enabled |
| `ENABLING` | `onEnable`, commands/listeners/services setup |
| `ENABLED` | Operational module |
| `QUIESCING` | Waiting for active typed-service leases before reload/disable |
| `DISABLING` | `onDisable`, command/resource cleanup |
| `DISABLED` | Loaded but intentionally inactive |
| `UNLOADING` | Services, shared APIs and class loader teardown |
| `UNLOADED` | Not loaded; can be validated/loaded again |
| `FAILED` | Load/enable/reload/rollback failure; last error retained |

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
    QUIESCING --> ENABLED
    DISABLING --> DISABLED
    DISABLED --> ENABLING
    DISABLED --> UNLOADING
    LOADED --> UNLOADING
    ENABLED --> UNLOADING
    UNLOADING --> UNLOADED
    UNLOADED --> VALIDATING
    VALIDATING --> FAILED
    LOADING --> FAILED
    ENABLING --> FAILED
    DISABLING --> FAILED
    UNLOADING --> FAILED
    FAILED --> UNLOADING
    FAILED --> VALIDATING
```

Invalid transitions are rejected. Module operations serialize transitions per module; the
manager also serializes reload/update transactions globally.

## Callbacks

`Module` / `AbstractModule` callbacks:

| Callback | Thread | Purpose |
|---|---|---|
| `onLoad()` | Paper main thread | Class-level setup before enable |
| `onEnable()` | Paper main thread | Register commands, listeners, tasks, services |
| `onDisable()` | Paper main thread | Stop module work; engine then closes tracked resources |

There is no separate `onUnload` callback. Release explicitly owned resources in
`onDisable` or register them through `trackResource` / `registerListeners` /
`trackTask` / `trackExecutor` / `context.diagnostics.registerHealthCheck`.

Managed commands, listeners, typed services, shared API ownership and tracked resources
are removed by the engine on disable/unload. If a module creates raw threads, static
singletons or third-party clients, it must release them itself.

## Load sequence

1. `ModuleJarReader` validates the jar before touching active modules.
2. Descriptor is enriched with `@ModuleDepend`, `@ModuleSoftDepend`, `@ModulePluginDepend`
   and `@ModuleSoftPluginDepend` annotations.
3. Required module and plugin dependencies are checked.
4. Jar resources under `<module-id>/` are extracted to `plugins/LazzEngine/modules/<id>/`.
5. `ModuleClassLoader` is created and the main class is loaded; constructor injection
   builds the module with `ModuleContext`.
6. `onLoad()` runs on the main thread; `LOADED` is recorded.
7. On enable, typed services registered by the module are checked, `onEnable()` runs,
   providers are applied and the module becomes `ENABLED`.

## Disable and unload

`disable` quiesces the dependent graph, calls `onDisable`, closes tracked resources,
unregisters commands/listeners and removes typed services. `unload` recursively unloads
dependents, closes resources/context, unregisters shared APIs, removes the class loader
and marks the module `UNLOADED`.

The engine never closes shared native services or objects owned by other modules. Native
services live for the Core lifetime.

## Reload and update

SAFE reload (default):

1. validate target jar/descriptor/graph;
2. back up jars and capture `StatefulModule` snapshots before unload;
3. quiesce typed services for affected owners;
4. unload dependents in reverse order, then target;
5. swap pending jar (update) only after old loaders close;
6. load shared dependencies first, then target/dependents;
7. enable previously enabled modules in one batched main-thread pass;
8. restore snapshots and verify loaded/enabled set;
9. on failure, restore backups and reload the previous generation.

`ISOLATED` is accepted only when the target has no direct or transitive dependents. There
is no `LIVE_SWAP`; replacing `Class` objects in an active loader is not safe.

Hot reload safety depends on module implementation quality. Unsafe static caches, raw
threads, unclosed libraries or external side effects can defeat class-loader unloading or
cause stale state even when the engine transaction succeeds. See [Hot Reload](HOT_RELOAD.md).

## Stateful modules

```kotlin
class CombatModule(context: ModuleContext) : AbstractModule("lazzcombat", context), StatefulModule {
    override val statePolicy = ModuleStatePolicy.STRICT

    override fun exportState(): ModuleStateSnapshot =
        ModuleStateSnapshot(1, mapOf("players" to combatPlayers))

    override fun restoreState(snapshot: ModuleStateSnapshot) {
        // rebuild runtime data from primitives/maps/lists only
    }
}
```

- Only loader-independent values are accepted: primitives, strings, lists, arrays and maps
  with string keys, bounded by `SnapshotData.Limits`.
- Snapshot IDs prevent duplicate application of the same snapshot.
- `STRICT` (default) aborts reload/rolls back on export or restore failure.
- `BEST_EFFORT` logs and continues; use only for non-critical state.
- Snapshots cannot contain module classes, lambdas, Bukkit objects or connections.

## Failure and recovery

- Load failure: partial state is cleaned; lifecycle `FAILED`, error recorded.
- Enable failure: providers/commands/resources rolled back, module marked `FAILED`.
- Reload failure: `ROLLED_BACK` if previous generation restored and verified;
  `ROLLBACK_FAILED` if restoration fails (affected modules remain `FAILED` and typed
  services unavailable).
- Diagnostics records module lifecycle failures/health. Admin commands expose
  `diagnose`, `health`, `reload-plan` and reload history.
