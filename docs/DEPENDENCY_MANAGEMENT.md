# Dependency Management

LazzEngine resolves three dependency layers:

1. **Module dependencies** (other LazzEngine modules, optional version ranges).
2. **Plugin dependencies** (other Paper plugins declared in the descriptor/annotations).
3. **Public API contracts** (typed services and shared exported packages).

Dependencies are validated before a module is loaded and re-planned before reloads.

## Descriptor

The jar must contain exactly one root `module-*.yml` descriptor.

```yaml
id: lazzcombat
name: LazzCombat
main: net.lazz.examples.combat.LazzCombatModule
package: net.lazz.examples.combat
version: 1.2.0

exports:
  - net.lazz.examples.combat.api

dependencies:
  - name: lazzpvp
    version: ">=1.0.0 <2.0.0"
    required: true
  - name: lazzchat
    required: false

pluginDepends:
  - Vault
  - ShopGUIPlus

pluginSoftDepends:
  - PacketEvents
```

Required descriptor fields: `id`, `name`, `main`, `package`, `version`.

- `id` must match `[a-z0-9][a-z0-9_-]{0,63}` and be lowercase.
- `version` should be `MAJOR.MINOR.PATCH`; non-semver versions disable constraint checks
  and produce a non-blocking validation warning.
- `exports` (legacy alias `apiPackages`) lists packages shared with consumers.
- Reserved exports are rejected: `java.*`, `javax.*`, `jdk.*`, `sun.*`, `kotlin.*`,
  `org.bukkit.*`, `io.papermc.*`, `net.lazz.core.*`, `net.lazz.shaded.*`.

## Version constraints

| Expression | Meaning |
|---|---|
| blank / `*` | Any version |
| `1.2.3` | Exact |
| `>=1.2.0 <3.0.0` | Conjunction (space-separated) |
| `^1.2.3` | Same major (`>=1.2.3 <2.0.0`) |
| `~1.2.3` | Same minor (`>=1.2.3 <1.3.0`) |
| `>=1.0.0 || <0.5.0` | Disjunction |
| `>=`, `<=`, `>`, `<`, `=` | Numeric semantic comparisons |

Required incompatibilities block load/enable. Optional version mismatches are warnings.
Unknown/missing provider versions fail an explicit constraint on a required dependency.

## Legacy forms and annotations

Legacy YAML `depends` / `softDepends` and annotations:

```kotlin
@ModuleDepend("lazzpvp")
@ModuleSoftDepend("lazzchat")
@ModulePluginDepend("Vault")
@ModuleSoftPluginDepend("PacketEvents")
class LazzCombatModule(...) : AbstractModule(...)
```

They become unconstrained requirements when no `dependencies` entry exists for the same
module. A versioned `dependencies` entry wins over legacy forms for the same id.

## Graph behavior

`ModuleDependencyGraph` provides:

- validation of missing/disabled required modules, version compatibility, cycles and
  duplicate exported packages;
- transitive dependency/dependent queries;
- topological load order (dependencies before consumers);
- reverse unload order;
- `SAFE` reload plans (target plus all active dependents/requirements);
- `ISOLATED` validation, rejected when any direct or transitive dependent is active.

Unrelated broken modules do not block reload plans for independent modules.

## Plugin dependencies

`pluginDepends` requires the named Bukkit plugin to be installed and enabled before the
module loads; a missing plugin blocks loading. `pluginSoftDepends` is informational.
Plugin checks happen at load/enable; installing a missing plugin requires reloading the
module.

## Exports and class identity

A module may export only its own public API packages. Consumers declare the provider as a
dependency; their `ModuleClassLoader` delegates those exact packages to the provider
loader. This preserves one `Class` identity for contracts, while private packages stay
child-first and isolated.

- Do not shade another module's API or engine/Paper classes.
- Two active modules cannot export the same package.
- Removing an exported package or incompatible public API from an updated jar is rejected
  while active dependents exist (`ApiCompatibilityChecker`).
- The implementation jar must contain its API classes because the server installs only the
  implementation jar.

## Typed service dependencies

Exporting a package is separate from registering a runtime service:

```kotlin
interface PvpApi {
    fun isInCombat(playerId: java.util.UUID): Boolean
    companion object { val KEY = moduleApiKey<PvpApi>("lazzpvp") }
}

@net.lazz.api.service.annotation.ModuleAPI("lazzpvp")
class PvpService : PvpApi, net.lazz.api.service.ModuleApiProvider<PvpApi> {
    override val apiKey = PvpApi.KEY
    override fun isInCombat(playerId: java.util.UUID) = false
}
```

`@ModuleAPI` services register their typed contract with owner, version and generation.
A consumer must declare the provider dependency; lookup checks state, owner and graph.
Use `Provider<T>` for lazy injection or `context.withService` for reload-safe calls.
Unknown/undeclared consumers are rejected.

Legacy `ModuleCallable` / `ModuleAPI.call` remains available for old modules but new
modules should use typed contracts.

## Reload planning with dependencies

For `A -> B -> C` (`A` depends on `B`, `B` on `C`), a SAFE reload of `B` affects `C`,
`B` and `A`; `C` is the target dependency and `A` a dependent. Unload runs dependents
first (`A`, then target), load runs dependencies first. `ISOLATED` is rejected because
dependents exist. Reload also backs up and restores the affected graph together.

See [Hot Reload](HOT_RELOAD.md), [Module Lifecycle](MODULE_LIFECYCLE.md) and
[Classloader Architecture](CLASSLOADER_ARCHITECTURE.md).
