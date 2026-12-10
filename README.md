# LazzEngine

LazzEngine is a modular runtime engine for Paper plugins. This repository contains only the engine/core project. Feature modules are developed in separate Gradle projects, built as their own jars, and placed in the runtime `plugins/LazzEngine/modules` folder.

## What It Supports

### SmartInventory dynamic rendering (RC.3 local candidate)

- Compatible `refresh()` calls update changed slots in the open inventory without a new
  `openInventory()` or full `updateInventory()` resync.
- The additive `SmartInventoryAdvancedApi` provides explicit refresh modes, batched slot
  and handler updates, keyed interactive provider items, and per-player navigation sessions.
- RC.2 `SmartInventoryApi` remains unchanged for existing modules. RC.3 is currently a
  local candidate and has not been published. See [dynamic SmartInventory docs](docs/SMART_INVENTORY.md)
  and the [migration guide](docs/SMART_INVENTORY_MIGRATION.md).

### V2 runtime

- Typed service registry (owner, version, generation, state, leases, dependents)
- Explicit package-level API sharing between module class loaders
- Version-aware dependency graph with topological load/unload order and cycle detection
- SAFE hot reload with backup, state snapshots, verification and automatic rollback
- ISOLATED reload when (and only when) no dependent exists
- Lifecycle state machine (`DISCOVERED ... FAILED`)
- Per-module resource registry (listeners, commands, tasks, executors, closeables)
- Diagnostics and health commands
- Compatibility bridge for `ModuleAPI` / `ModuleCallable`

### Native diagnostics, incidents and Discord (RC.4)

- Native `DiagnosticsService` for Core, native services, modules and managed callbacks.
- Grouped incidents with fingerprinting, sanitization, JSONL persistence and retention.
- Health states, passive incident pressure and active off-thread health checks.
- Optional Discord webhook notifications with routing, rate limits, retries and circuit
  breaker; local diagnostics work with Discord disabled.
- Optional in-game chat/action-bar/sound alerts for authorized administrators, login
  summaries and clickable incident links.
- Discord message updates for recurring incidents (configurable, throttled) with summary
  fallback.
- Main-menu `Diagnostics & Alerts` indicator with engine state, severity counts, degraded
  modules, unavailable services and the latest incident.
- `/lazz diagnostics` commands, diagnostics centre, settings menu and per-module health.
- Public `net.lazz.api.diagnostics` contracts; modules use `context.diagnostics`.
- Additive RC.4 API; RC.3-compiled consumers continue to load.

### Existing features

- Runtime module load, unload, enable, disable, and reload
- Isolated `ModuleClassLoader` per module
- Module API exposure with `@ModuleAPI`
- Automatic `UserDataProvider` discovery with `@UserData`
- Command DSL with permissions, subcommand permissions, cooldowns and visibility
- Per-module config and JSON language files
- Module dependencies by annotation and plugin dependencies by `module-*.yml`

## Project Layout

```text
LazzEngine/
|- api/              public lazzengine-api contracts
|- core/             engine and native services
|- docs/
|- examples/
|- integration/
`- libs/
   |- lazzengine-api.jar
   `- core-lib.jar    legacy compile artifact
```

At runtime the plugin creates:

```text
/plugins/LazzEngine/
|- config.yml
|- modules.yml
|- messages/
`- modules/
   |- moneyexample.jar
   |- otherexample.jar
   `- sharkautopickup.jar
```

When a module is loaded, its internal resources are extracted to:

```text
/plugins/LazzEngine/modules/<module-id>/
|- config.yml
`- messages/
   |- pt_br.json
   `- en_us.json
```

## Build

Build the engine:

```powershell
# packaging is guarded by production=true in core/version.txt
.\gradlew.bat :core:build
```

Compile and test without packaging:

```powershell
.\gradlew.bat :core:compileKotlin
.\gradlew.bat :core:test
```

Build the public API artifact:

```powershell
.\gradlew.bat :api:jar
```

`libs/lazzengine-api.jar` is the independent public contract artifact. New external
modules can resolve `net.lazz:lazzengine-api` from GitHub Packages; the legacy
`libs/core-lib.jar` remains for old modules that import `net.lazz.core.*`. The API
version is read from `core/version.txt`; new modules should use `compileOnly` and must
not depend on Core internals. See [the API artifact guide](docs/API_ARTIFACT.md) and
[publishing and credentials](docs/API_PUBLISHING.md).

Opt-in stress and GC probes:

```powershell
.\gradlew.bat ":core:test" "-Dlazz.stress=true" "-Dlazz.gc.test=true" "--tests" "*ModuleClassLoaderCycleTest"
```

External modules are built in their own repositories/projects. See
[external module projects](docs/external-modules.md) and the V2 examples under
`examples/`.

### Isolated integration testing

A non-production Paper integration harness lives under `integration/`. It builds a
separate test jar without relaxing the production guard:

```powershell
.\gradlew.bat :core:integrationTestJar
```

See [integration/README.md](integration/README.md) for Paper 1.21.8/1.21.10 setup and
the boot/hotreload/failures/statepolicy/activity/persistence/rollbackfail/cycles scenarios.

## Runtime Control

The core commands are `/lm` and `/lazz modules` (alias `/lazzengine modules`).

```text
/lazz modules list
/lazz modules info <module>
/lazz modules load <module>
/lazz modules unload <module>
/lazz modules reload <module> [SAFE|ISOLATED]
/lazz modules update <module>
/lazz modules rollback <module>
/lazz modules dependencies <module>
/lazz modules diagnose <module>
/lazz modules reload-plan <module> [SAFE|ISOLATED]
/lazz modules health
```

Legacy aliases are preserved:

```text
/lm list
/lm info moneyexample
/lm enable sharkautopickup
/lm disable sharkautopickup
/lm reload sharkautopickup
/lm load otherexample
```

`update` consumes `plugins/LazzEngine/modules/<id>.jar.pending`. The update is validated
and backed up before the active graph is touched; a failure restores the previous jar.

Module enable state is persisted in `plugins/LazzEngine/modules.yml`:

```yaml
modules:
  otherexample:
    enabled: true
  moneyexample:
    enabled: true
  sharkautopickup:
    enabled: false
```

New modules are added to this file automatically with `enabled: false`. Entries for removed jars are also removed automatically.

## Module Descriptor

Every module jar must include a descriptor like `module-otherexample.yml`:

```yaml
id: otherexample
name: Otherexample
main: net.lazz.modules.otherexample.OtherexampleModule
package: net.lazz.modules.otherexample
version: 1.0.0
exports:
  - net.lazz.modules.otherexample.api
dependencies:
  - name: moneyexample
    version: ">=1.0.0 <2.0.0"
    required: true
  - name: optional-module
    required: false
pluginDepends:
  - Vault
pluginSoftDepends:
  - ShopGUIPlus
```

Rules:

- `id` is unique and matches `[a-z0-9][a-z0-9_-]{0,63}`.
- `main` points to the module class and must exist in the jar.
- `package` is used by the module scanners.
- `exports` lists the public packages consumers may share. Keep private implementation
  packages out of this list.
- `dependencies` supports `>=`, `<=`, `>`, `<`, `^`, `~`, `||` and `*`.
- Legacy `depends` / `softDepends` and the annotations still work.

## Creating a Module

Modules are no longer created inside this repository. A module is a separate Gradle project
that imports `net.lazz:lazzengine-api` from GitHub Packages as `compileOnly`.
`libs/core-lib.jar` remains only for legacy modules that still import `net.lazz.core.*`.

Minimal external module structure:

```text
YourModule/
|- build.gradle.kts
`- src/main/
   |- kotlin/net/lazz/modules/yourmodule/
   |  |- YourmoduleModule.kt
   |  |- YourmoduleCommand.kt
   |  |- YourmoduleService.kt
   |  `- YourDataProvider.kt
   `- resources/
      |- module-yourmodule.yml
      `- yourmodule/
         |- config.yml
         `- messages/
            |- pt_br.json
            `- en_us.json
```

Example module class:

```kotlin
class YourmoduleModule(
    engine: LazzEngine,
    context: ModuleContext
) : AbstractModule(id = "yourmodule", context = context) {

    override fun onEnable() {
        registerCommands(YourmoduleCommand())
        registerPermissions("yourmodule.admin")
    }
}
```

Useful helpers from `AbstractModule`:

- `registerCommands(...)`
- `registerListeners(...)`
- `registerPermissions(...)`

## Module Dependencies

Use annotations for module-to-module dependency:

```kotlin
@ModuleDepend("moneyexample")
class ShopModule(context: ModuleContext) : AbstractModule(id = "shopmodule", context = context)
```

Optional dependency:

```kotlin
@ModuleSoftDepend("moneyexample")
class OtherexampleModule(context: ModuleContext) : AbstractModule(id = "otherexample", context = context)
```

## Command System

Module commands implement `ModuleCommandExecutable` and are registered through `ModuleCommandRegistry`.

Example:

```kotlin
class OtherexampleCommand : ModuleCommandExecutable {

    override fun register(registry: ModuleCommandRegistry) {
        registry.command("money") {
            aliases = listOf("cash", "bal")

            permission = "cash.money"
            subCommandPermissions(
                "add" to "cash.money.add",
                "remove" to "cash.money.remove",
                "set" to "cash.money.set"
            )

            hideWithoutPermission = false
            hideSubCommandsWithoutPermission = true
            messageMode = CommandMessageMode.ACTIONBAR

            permissionMessageUser = "command.no_permission"

            cooldown = 3000
            cooldownBypassPermission = "cash.money.bypasscooldown"
            cooldownMessageUser = "command.cooldown"

            argument("action", ModuleArgType.STRING) {
                suggestions("view", "add", "remove", "set")
            }

            argument("target", ModuleArgType.PLAYER)

            argument("amount", ModuleArgType.INTEGER) {
                subCommands("add", "remove", "set")
                suggestions("100", "500", "1000")
            }

            executesCtx { ctx ->
                val action = ctx.getString("action")
                val target = ctx.getPlayer("target")
                val amount = ctx.getInt("amount")

                ctx.sender.sendMessage("action=$action target=$target amount=$amount")
            }
        }
    }
}
```

Supported argument types:

- `ModuleArgType.STRING`
- `ModuleArgType.INTEGER`
- `ModuleArgType.PLAYER`
- `ModuleArgType.DOUBLE`
- `ModuleArgType.BOOLEAN`

Important command features:

- base permission and per-subcommand permission
- hidden root command when lacking permission
- hidden subcommands when lacking subcommand permission
- chat or actionbar for automatic registry messages
- cooldown with bypass permission
- raw args legacy executor with `executes { sender, args -> }`
- typed context executor with `executesCtx { ctx -> }`

Automatic placeholders used by registry messages:

- `{permission}`
- `{command}`
- `{seconds}`
- `{time}`

## Language Files

Core and modules use JSON language files.

Example `pt_br.json`:

```json
{
  "command": {
    "no_permission": "&cVoce nao tem permissao para usar este comando.",
    "cooldown": "&cAguarde {seconds} segundos antes de usar {command} novamente."
  }
}
```

Messages are resolved by `LanguageService`, and module code can use the current user language through `UserService` and `User`.

## User Data

User data providers are discovered automatically with `@UserData`.

Example:

```kotlin
data class MoneyData(
    var balance: Int = 0
)

@UserData("money")
class MoneyDataProvider(
    fileService: FileService
) : UserDataProvider<MoneyData> {

    private val config = fileService.getYaml("modules/moneyexample/config.yml")

    override fun load(uuid: UUID, global: DataDocument, server: DataDocument): MoneyData {
        val default = config.get().getInt("start-balance")
        val balance = global.getInt("money.balance") ?: default
        return MoneyData(balance)
    }

    override fun save(user: User, data: MoneyData, global: DataDocument, server: DataDocument) {
        global.set("money.balance", data.balance)
    }
}
```

## Module API

Expose services to other modules with a typed contract and `@ModuleAPI`.

```kotlin
interface MoneyApi {
    fun balance(uuid: UUID): Int

    companion object {
        val KEY = moduleApiKey<MoneyApi>("moneyexample")
    }
}

@ModuleAPI("moneyexample")
class MoneyService(
    private val users: UserServiceApi
) : MoneyApi, ModuleApiProvider<MoneyApi> {

    override val apiKey = MoneyApi.KEY

    override fun balance(uuid: UUID): Int {
        val user = users.getLoaded(uuid) ?: return 0
        return user.getOrThrow<MoneyData>().balance
    }
}
```

Consume it from another module without importing Core classes:

```kotlin
class ShopModule(
    context: ModuleContext,
    private val users: UserServiceApi
) : AbstractModule(id = "shopmodule", context = context) {

    override fun onEnable() {
        val money = context.requireService(MoneyApi::class)
        val balance = money.balance(playerId)
    }
}
```

The implementation jar declares `exports: [net.lazz.modules.moneyexample.api]`. Consumers
must not shade that package. The legacy string bridge (`ModuleAPI.call`) remains
available for old modules but is deprecated.

## Notes

- `disable/enable` is a soft runtime toggle for an already loaded module.
- `load/unload/reload` is the hard lifecycle used when the jar itself changes.
- module commands are registered through the core command system, not by direct Bukkit
  registration inside the module.
- the V2 examples under `examples/` are the best source of truth for the API split.
- string APIs (`ModuleAPI.call`) remain compatible but are deprecated; new contracts
  should be typed and injected/resolved through `ModuleApiKey`.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Class loaders](docs/CLASSLOADER_ARCHITECTURE.md)
- [Hot reload and rollback](docs/HOT_RELOAD.md)
- [Module development](docs/MODULE_DEVELOPMENT.md)
- [Migration to V2](docs/MIGRATION_V2.md)
- [Phase 0 audit](docs/AUDIT_V2.md)
- [Test report](docs/TEST_REPORT.md)
- [Benchmarks](docs/BENCHMARKS.md)
- [Roadmap](docs/ROADMAP.md)
- [Lazz Diagnostics](docs/DIAGNOSTICS.md)
- [Health monitoring](docs/HEALTH_MONITORING.md)
- [Diagnostics API](docs/DIAGNOSTICS_API.md)
- [Discord integration](docs/DISCORD_INTEGRATION.md)
- [Release candidate](docs/RELEASE_CANDIDATE.md)
- [Changelog](CHANGELOG.md)
