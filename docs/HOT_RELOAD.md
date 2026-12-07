# Hot Reload

## SAFE (default)

```mermaid
sequenceDiagram
    participant Admin
    participant Engine
    participant Graph
    participant Registry as Service Registry
    participant Loaders
    Admin->>Engine: reload lazzpvp SAFE
    Engine->>Graph: validate + plan(target)
    Graph-->>Engine: affected + load/unload order
    Engine->>Engine: backup jars + export state snapshots
    Engine->>Registry: quiesce(affected, timeout)
    Registry-->>Engine: leases drained or timeout
    Engine->>Loaders: unload dependents in reverse order
    Engine->>Loaders: unload target, close loaders
    Engine->>Loaders: load target, then dependents
    Engine->>Registry: register new generation services
    Engine->>Engine: restore snapshots
    Engine->>Engine: verify loaded/enabled set
    alt any step fails
        Engine->>Engine: unload partial generation
        Engine->>Engine: restore backup jars
        Engine->>Loaders: load + enable old generation
        Engine->>Engine: verify; else mark FAILED and unavailable
    end
    Engine-->>Admin: success / rolled back / rollback failed
```

### Steps

1. Inspect the target jar; refresh descriptor and annotations.
2. Build the dependency graph and a reload plan.
3. Reject missing required deps, version mismatches, cycles, duplicate exports and
   ISOLATED plans with dependents.
4. Capture jar backups and `StatefulModule` snapshots **before** unload.
5. Quiesce typed services for every affected owner; wait up to
   `module-reload-timeout-ms`.
6. Unload dependents first, then the target, in reverse topological order.
7. Swap the jar (update path) only after all old loaders are closed. This is required
   on Windows, where replacing an open jar fails.
8. Load in topological order and enable the modules that were enabled before.
9. Restore plain, loader-independent snapshots.
10. Verify the loaded/enabled set.
11. On failure, restore backups and reload the old graph. If rollback fails, modules
    stay `FAILED`/unavailable and the admin receives both errors.

## ISOLATED

Allowed only when the graph has no direct or transitive dependents. The plan is rejected
otherwise, because consumers hold API classes from the provider's loader and Java cannot
swap those `Class` objects in place.

## LIVE_SWAP

Not shipped. A safe implementation would need a stable API loader per contract plus
indirect dispatch (proxies or a holder). The project prioritizes correctness over a
partially safe swap.

## Update workflow

Place the new jar at:

```
plugins/LazzEngine/modules/<id>.jar.pending
```

Then:

```text
/lazz modules reload-plan <id>
/lazz modules update <id>
```

`update` validates the jar, checks dependent version constraints and exported API
compatibility, backs up the current jar, then runs the SAFE transaction.

## Rollback

```mermaid
flowchart TD
    Fail[New generation failed] --> Unload[Unload partially initialized modules]
    Unload --> Restore[Restore backed-up jars]
    Restore --> Reload[Load + enable previous generation]
    Reload --> Verify{Verification passed?}
    Verify -- yes --> Done[ROLLED_BACK]
    Verify -- no --> Safe[Mark FAILED and services UNAVAILABLE]
    Safe --> Report[Report original + rollback errors]
```

```text
/lazz modules rollback <id>
```

The latest backup is restored through the same unload-before-swap transaction. A safety
backup of the current generation is taken first so a failed rollback can be reverted.

## State contracts

A module can implement `StatefulModule`:

```kotlin
override fun exportState(): ModuleStateSnapshot =
    ModuleStateSnapshot(1, mapOf(
        "inCombat" to combat.mapValues { it.value - System.currentTimeMillis() }
    ))

override fun restoreState(snapshot: ModuleStateSnapshot) {
    // Rebuild runtime objects from primitives only.
}
```

Snapshots reject arbitrary objects. Never store classes, lambdas or Bukkit objects from
the old loader.

## Failure semantics

| Outcome | Meaning |
|---|---|
| `SUCCESS` | New generation loaded and verified |
| `REJECTED` | Plan invalid, quiesce timeout, or no artifact |
| `ROLLED_BACK` | New generation failed; old generation restored and verified |
| `ROLLBACK_FAILED` | Old generation could not be restored; modules are safe/unavailable |

## Database / irreversible state

Rollback restores jars and in-memory snapshots. It cannot undo committed database
transactions. Modules that migrate data must implement their own forward/backward
migration and must not run destructive migrations during `onEnable` before validation.
