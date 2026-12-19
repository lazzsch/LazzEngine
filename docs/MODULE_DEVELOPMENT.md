# Module Development (V2)

## 1. Project layout

Modules are external Gradle projects. A module that exposes an API has two artifacts:

```
LazzPvP/
|- lazz-pvp-api/       contracts published to Maven (compileOnly for consumers)
`- lazz-pvp/           implementation jar installed on the server
```

The implementation jar must also contain its API classes, because the server only
installs that jar. See `examples/lazz-pvp/build.gradle.kts`.

Related guides: [Getting Started](GETTING_STARTED.md), [Service Catalog](SERVICE_CATALOG.md),
[Module Lifecycle](MODULE_LIFECYCLE.md), [Dependency Management](DEPENDENCY_MANAGEMENT.md),
[Language API](LANGUAGE_API.md), [Task API](TASK_API.md), [File API](FILE_API.md),
[SmartInventory](SMART_INVENTORY.md) and [Diagnostics API](DIAGNOSTICS_API.md).

## 2. Engine dependency

New modules use the independent public artifact:

```kotlin
dependencies {
    compileOnly("net.lazz:lazzengine-api:2.0.0-rc.7")
    compileOnly("io.papermc.paper:paper-api:1.21.10-R0.1-SNAPSHOT")
    implementation(kotlin("stdlib"))
}
```

`libs/core-lib.jar` is the legacy artifact and is **not** the recommended dependency for
new modules. It still exists for modules compiled against Core internals. See
`docs/API_ARTIFACT.md` for the GitHub Packages repository and secure credential setup.
The engine and API use the same version from `core/version.txt`; published versions are
immutable. Prefer fixed versions in released modules.

For a reusable Kotlin DSL build template with GitHub Packages credentials, Java 21,
Paper API, and version selection, copy
[`docs/templates/external-module.build.gradle.kts`](templates/external-module.build.gradle.kts)
into the module project. Use its fixed default for releases. For development, run
`./gradlew -PlazzengineApiVersion=latest.integration compileKotlin`; dynamic versions
have zero-second Gradle metadata caching in that template. Restore a fixed version
before releasing the module.

Do not shade the engine, Paper API or another module's API into your jar. The engine's
class loader treats those packages as parent-first.

For dynamic menu updates, slot/handler updates, interactive providers and navigation,
see [SmartInventory rendering](SMART_INVENTORY.md) and the
[migration guide for custom renderers](SMART_INVENTORY_MIGRATION.md).

## 3. Descriptor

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

Rules:

- `id` matches `[a-z0-9][a-z0-9_-]{0,63}`.
- `version` should be `MAJOR.MINOR.PATCH`.
- `exports` is the only legal way to share packages. It is rejected for `java.*`,
  `kotlin.*`, Paper and engine packages.
- Legacy `depends` / `softDepends` are accepted as unconstrained requirements.

## 4. Module entry point

New modules use the public API base:

```kotlin
class LazzCombatModule(
    engine: LazzEngine,
    context: ModuleContext,
    private val pvp: Provider<PvpApi>
) : AbstractModule(id = "lazzcombat", context = context) {

    override fun onEnable() {
        registerListeners(CombatListener(pvp.get()))
    }
}
```

The Core injects `LazzEngine`, `ModuleContext` and native service contracts
(`FileServiceApi`, `TaskServiceApi`, `UserServiceApi`, ...). The concrete Core classes
never appear in a new module's imports.

Legacy modules may continue to receive `Core` and `ModuleService` from `core-lib.jar`.

## 4.1 Diagnostics inside a module

`context.diagnostics` is module-scoped and available without importing Core classes:

```kotlin
context.diagnostics.error(
    message = "Failed to update hologram",
    service = "HologramRenderer",
    operation = "updateHologram",
    throwable = exception,
    attributes = mapOf("hologramId" to hologramId)
)

context.diagnostics.reportHealth(
    service = "HologramRenderer",
    status = HealthStatus.DEGRADED,
    message = "Packet rendering temporarily unavailable"
)
```

Health checks are removed on unload automatically. See [DIAGNOSTICS_API.md](DIAGNOSTICS_API.md)
and [HEALTH_MONITORING.md](HEALTH_MONITORING.md).

`context.diagnostics` is automatically attributed to the module. Managed module tasks
also carry the module context through the task adapter. For code outside managed
boundaries (raw threads, unmanaged listeners, third-party callbacks), capture manually:

```kotlin
try {
    runUnmanagedWork()
} catch (failure: Throwable) {
    context.diagnostics.error(
        message = "Unmanaged callback failed",
        service = "MyWorker",
        operation = "runUnmanagedWork",
        throwable = failure
    )
    throw failure
}
```

Do not both log a throwable and report the same failure unless the messages intentionally
represent different incidents; the engine groups duplicates, but manual double reports
still increment occurrences.

## 4.2 Module detail menu buttons

Modules can add a button to their own page in the Core module menu (`/lm` -> module)
through `context.registerMenuButton(...)`:

```kotlin
import net.lazz.api.module.ModuleMenuButton

class HologramMenuButton : ModuleMenuButton {

    override fun slot(): Int = 12

    override fun item(player: Player, moduleId: String, context: ModuleContext): ItemStack =
        ItemStack(Material.END_CRYSTAL).apply {
            val meta = itemMeta ?: return@apply
            meta.setDisplayName("§bHologramas")
            meta.lore = listOf("§7Abra a configuração do módulo.")
            itemMeta = meta
        }

    override fun click(
        player: Player,
        moduleId: String,
        context: ModuleContext,
        click: ClickType
    ) {
        player.performCommand("vh")
    }
}

override fun onEnable() {
    context.registerMenuButton(HologramMenuButton())
}
```

The returned `AutoCloseable` removes only that registration. Registrations are also tied
to the module generation and are removed automatically when the module is disabled or
unloaded. The callbacks run on the server thread and receive the module's public
`ModuleContext`, so no Core implementation class is required. Inside an `AbstractModule`,
`registerMenuButton(button)` is also available as a shortcut.

Built-in module page actions occupy slots `11` (info), `13` (diagnostics), `14`
(enable/disable) and `15` (reload). Slot `12` is available for a module button; collisions
with built-in and SmartInventory reserved slots are ignored. Buttons remain available to
legacy modules compiled against `core-lib.jar` (`ModuleService.registerMenuButton`).

Constructor injection supports:

- `Core` / `JavaPlugin`
- `LazzEngine` / `ModuleContext` (public API)
- native service contracts from `lazzengine-api`
- engine services registered in `ServiceRegistry`
- typed contracts of declared dependencies, if the provider is already enabled
- `Provider<T>` for lazy resolution
- `ModuleModel`

**Important:** modules are loaded before providers are enabled. A direct constructor
parameter of another module's API may fail at load time. Use `Provider<T>` or resolve in
`onEnable`:

```kotlin
val api = context.requireService(PvpApi::class)
```

## 5. Expose an API

API artifact:

```kotlin
interface PvpApi {
    fun isInCombat(playerId: UUID): Boolean
    companion object { val KEY = moduleApiKey<PvpApi>("lazzpvp") }
}
```

Implementation:

```kotlin
@ModuleAPI("lazzpvp")
class PvpService : PvpApi, ModuleApiProvider<PvpApi>, ModuleService {
    override val apiKey = PvpApi.KEY
    // ...
}
```

Declare `exports: [net.lazz.examples.pvp.api]` in the implementation descriptor.

Consumers resolve the typed contract through the module context after declaring the
provider dependency:

```kotlin
val api = context.requireService(PvpApi::class) // or context.requireService(PvpApi.KEY)
```

or inject `Provider<PvpApi>`. The typed lookup checks owner, generation, service state and
the dependency graph. A consumer that did not declare the owner is rejected. For calls
that may overlap a provider reload use `context.withService(PvpApi::class.java) { ... }`.
The legacy string `ModuleAPI` bridge remains for old modules but is deprecated for new
code.

## 6. Resources

Register everything the engine can release:

```kotlin
registerListeners(MyListener())       // tracked automatically
trackTask(server.scheduler.runTaskTimer(plugin, task, 20L, 20L))
trackExecutor(executor)
trackResource("http") { httpClient.close() }
```

Resources close in reverse order on disable/unload. Shared resources (core services,
other modules' objects) must not be closed by a module. Resources created outside the
engine (raw threads, static singletons, third-party libraries) require module
cooperation: the engine cannot discover them.

Do not use `Thread.stop()`, `System.gc()` or unsafe shutdown tricks.

## 7. Hot reload state

Implement `StatefulModule` if the module must survive a reload:

```kotlin
override fun exportState() = ModuleStateSnapshot(1, mapOf(
    "sessions" to sessions.mapValues { it.value.toEpochMilli() }
))

override fun restoreState(snapshot: ModuleStateSnapshot) {
    // only primitives, lists and maps - no old-class objects
}
```

Snapshots are validation-checked before storage. They must not contain module classes,
lambdas, Bukkit objects or database connections.

## 8. Services and calls

For calls that can race with a reload, use a lease:

```kotlin
val inCombat = context.withService(PvpApi::class.java) { api ->
    api.isInCombat(playerId)
}
```

A direct `require` starts only while the service is AVAILABLE, but the engine cannot
wait for it. Leases let a reload drain in-flight work. `withServiceAsync` holds the lease
for the returned `CompletionStage`.

## 9. Lifecycle contract

- `onLoad`: class-level setup. Runs once per load, on the main thread.
- `onEnable`: register listeners, commands, tasks and services. Runs on the main thread.
- `onDisable`: stop module work. The engine then closes tracked resources and commands.
- `onUnload`: there is no separate callback; release anything not tracked in `onDisable`.

A failure during load/enable triggers cleanup and a `FAILED` state. A reload may then
roll back to the previous jar.

## 10. Java modules

The runtime is Kotlin-first but Java modules are supported: the command DSL is optional,
`AbstractModule` can be subclassed from Java, annotations are runtime-retained, and the
class loader/DI paths use Java reflection. Java modules must still follow the same API
split and `compileOnly` rules. The nullability annotations are not required for the
engine to work.

## 11. Testing a module

The example build (`examples/`) compiles the API/implementation split. A module should
also provide tests for its own services. Engine integration tests require a real Paper
server; see `TEST_REPORT.md` for what is and is not automated.
