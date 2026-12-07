# Migration to LazzEngine V2

## Compatibility policy

V2 keeps the old public surface working:

- `@ModuleAPI(name)` and `ModuleAPI.call(...)` / `callAs(...)` still work.
- `ModuleCallable` is still supported and avoids reflection.
- `@ModuleDepend` / `@ModuleSoftDepend` still work without version ranges.
- Legacy `depends` / `softDepends` descriptor fields are converted to requirements.
- `AbstractModule`, `ModuleService` (module lifecycle) and the command DSL are unchanged.
- `/lm` remains an alias of the V2 management command.

Deprecated or superseded, but **not removed**:

| Old | New |
|---|---|
| `ModuleAPI.registerGlobal(name, instance, module)` | `ModuleAPI.registerGlobal(ModuleApiKey<T>, instance, module)` |
| `ModuleAPI.require(key)` | `ModuleAPI.require(key, consumer)` (typed + dependent check) |
| string API calls | typed `PvpApi` + `Provider<PvpApi>` |
| `URLClassLoader` per module (internal) | `ModuleClassLoader` + `SharedApiRegistry` |
| unversioned `depends` | `dependencies:` with semver constraints |
| best-effort reload | SAFE reload + backup + rollback |

## Step-by-step

### 0. Choose the public API artifact

New modules compile against `net.lazz:lazzengine-api` (or
`libs/lazzengine-api.jar` locally). Do not import `net.lazz.core.*` in new code.
`core-lib.jar` is legacy and remains for modules written against Core internals.

### 1. Split the API

Create `<module>-api` with only interfaces, value types and the `ModuleApiKey`.
Publish it to Maven or a local repository. The implementation depends on it as
`compileOnly` and bundles the API classes into the implementation jar.

Consumers must use `compileOnly` for that artifact, never `implementation`/shade.

### 2. Declare exports

Implementation descriptor:

```yaml
exports:
  - net.lazz.pvp.api
```

Without `exports`, consumers will not see the provider's API class identity.

### 3. Add version constraints

```yaml
dependencies:
  - name: lazzpvp
    version: ">=2.0.0 <3.0.0"
    required: true
  - name: lazzchat
    required: false
```

A required mismatch blocks load. An optional mismatch is a warning.

### 4. Replace dynamic calls

Before:

```kotlin
val money = ModuleAPI.callAs<Int>("money", "get", uuid)
```

After:

```kotlin
val api = ModuleAPI.require(MoneyApi.KEY, consumer = "shop")
val money = api.get(uuid)
```

No reflection is involved in the typed path.

### 5. Track resources

Move listeners/tasks/executors to `registerListeners`, `trackTask`, `trackExecutor` or
`trackResource`. This is required for reliable unload.

### 6. Add snapshots if needed

Implement `StatefulModule` for data that must survive a reload. Use only primitives,
lists and maps.

### 7. Test the upgrade

```text
/lazz modules reload-plan <module>
/lazz modules diagnose <module>
/lazz modules update <module>
```

Check `health` and logs before enabling the update in production.

## Removed internals

The old internal `ModuleCommandScanner`, `ModuleListenerScanner`,
`ModuleListenerRegistry` and `ModuleCommandMapService` were already absent from the
current baseline (commands use `ModuleCommandRegistry` and listeners use
`AbstractModule.registerListeners`). V2 does not reintroduce them.

## Rollback limits

Rollback restores jars and engine snapshots. It cannot undo committed database changes.
Modules must provide their own reversible migrations.
