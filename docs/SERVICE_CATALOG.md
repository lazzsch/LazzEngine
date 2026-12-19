# Service Catalog

LazzEngine exposes typed public contracts in `net.lazz.api`. Native implementations live
inside the Core (`net.lazz.core.services.*`); external modules must compile against the
`lazzengine-api` artifact, never against Core implementation classes.

## How to obtain a service

Constructor injection (recommended):

```kotlin
class MyModule(
    context: ModuleContext,
    private val files: FileServiceApi,
    private val tasks: TaskServiceApi,
    private val diagnostics: net.lazz.api.diagnostics.DiagnosticsApi
) : AbstractModule("mymodule", context)
```

Context lookup:

```kotlin
val files = context.requireService(FileServiceApi::class)
val optional = context.getServiceOrNull(FileServiceApi::class)
val diagnostics = context.diagnostics // module-scoped wrapper
```

Global engine lookup:

```kotlin
val engine: LazzEngine = context.engine
val tasks = engine.requireService(TaskServiceApi::class)
```

Native services are owned by the Core and live for the Core lifetime. Provider module
services may reload; use `context.withService(...)` / `withServiceAsync(...)` to hold a
generation lease, or `Provider<T>` for lazy injection. Do not close native services.

## Contract map

| Service | Interface(s) | Implemented by | Docs |
|---|---|---|---|
| Engine | `LazzEngine`, `ModuleManager` | Core | this page |
| Module | `ModuleContext`, `Module`, `AbstractModule`, `ModuleLogger`, `ModuleMenuButton`, `ServiceLeaseInfo` | Core + API base | [Module Development](MODULE_DEVELOPMENT.md) |
| Diagnostics | `DiagnosticsApi`, `DiagnosticSnapshot`, `HealthSnapshot`, `DiagnosticEvent`, `DiagnosticStatistics`, `HealthCheck`, `HealthCheckResult`, enums | `DiagnosticsService` | [Diagnostics API](DIAGNOSTICS_API.md) |
| SmartInventory | `SmartInventoryServiceApi`, `SmartInventoryApi`, `SmartInventoryAdvancedApi`, `SmartInventorySessionApi`, `SmartInventoryEntry`, `SmartInventorySlotApi` | `SmartInventoryService` | [SmartInventory](SMART_INVENTORY.md) |
| File | `FileServiceApi`, `FileObjectApi` | `FileService` | [File API](FILE_API.md) |
| Task | `TaskServiceApi` | `TaskService` | [Task API](TASK_API.md) |
| Language | `LanguageServiceApi` | `LanguageService` | [Language API](LANGUAGE_API.md) |
| User | `UserServiceApi`, `UserApi`, `UserDataProviderApi` | `UserService` | this page |
| Database | `DatabaseServiceApi`, `DataCollectionApi`, `DataDocumentApi` | `DatabaseService` | this page |
| Log | `LogServiceApi`, `ModuleLogger` | `LogService` | this page |
| GeoIP | `GeoIPServiceApi` | `GeoIPService` | this page |
| Restart | `RestartServiceApi` | `RestartService` | this page |
| Module API | `ModuleApiKey`, `ModuleApiProvider`, `@ModuleAPI` | Module runtime registry | [Dependency Management](DEPENDENCY_MANAGEMENT.md) |
| Commands | `CommandRegistry`, `ModuleCommand`, `CommandBuilder`, `CommandContext`, `CommandDefinition` | Module command registry | [Module Development](MODULE_DEVELOPMENT.md) |
| State | `StatefulModule`, `ModuleStateSnapshot`, `SnapshotData`, `ModuleStatePolicy` | Module reload runtime | [Hot Reload](HOT_RELOAD.md) |

## LazzEngine and ModuleManager

`LazzEngine` is the public engine surface injected into modules:

```kotlin
interface LazzEngine {
    val plugin: JavaPlugin
    val dataDirectory: File
    fun <T : Any> serviceOrNull(type: KClass<T>): T?
    fun <T : Any> requireService(type: KClass<T>): T
    fun modules(): ModuleManager
}
```

`ModuleManager` exposes `isEnabled`, `isLoaded`, typed `serviceOrNull(contract, consumer)`
and `healthReport()`. `dataDirectory` is the Core data folder (normally
`plugins/LazzEngine`). Use FileService for file paths relative to that folder.

## ModuleContext, Module and ModuleLogger

`ModuleContext` is the per-module API: `engine`, `moduleId`, `logger`, `diagnostics`,
`commands`, service lookup/leases, `createSmartInventory`, `registerUserDataProvider`,
`registerMenuButton`, `trackResource` and `registerPermission`.

`registerMenuButton(ModuleMenuButton)` adds a custom button to the module's detail page
in `/lm`. The callback receives the module's `ModuleContext`, runs on the server thread,
and is removed automatically on disable/unload (or through the returned `AutoCloseable`).
See [Module Development](MODULE_DEVELOPMENT.md#42-module-detail-menu-buttons).

`AbstractModule` adds `registerCommands`, `registerPermissions`, `registerListeners`,
`trackTask`, `trackExecutor` and `trackResource`. See
[Module Development](MODULE_DEVELOPMENT.md).

`ModuleLogger` has `debug`, `info`, `warn`, `error` and `error(message, throwable)`. The
throwable overload is captured as a module-owned diagnostic when logger diagnostics
capture is enabled. Module log prefix is the module id.

## DiagnosticsApi (RC4)

Native incident and health API, obtained from `context.diagnostics` (module-scoped) or
`engine.requireService(DiagnosticsApi::class)` (global). Main operations:

```kotlin
context.diagnostics.report(severity, message, service, operation, throwable, attributes)
context.diagnostics.info / warning / error / critical(...)
context.diagnostics.reportHealth(service, status, message, attributes)
context.diagnostics.registerHealthCheck(id, interval, timeout, check)
context.diagnostics.incidentsForModule(moduleId, limit)
context.diagnostics.incidentsForService(service, limit)
context.diagnostics.incident(id)
context.diagnostics.acknowledge / investigate / resolve / suppress / reopen(...)
context.diagnostics.healthForModule / healthForService / moduleHealth / serviceHealth
context.diagnostics.statistics()
context.diagnostics.serverInfo()
context.diagnostics.subscribe(listener)
```

`context.diagnostics` forces reports to the owning module and registers health checks as
module resources. Reporting is safe from any thread. See
[Diagnostics API](DIAGNOSTICS_API.md).

## SmartInventoryService

`SmartInventoryServiceApi.create(ownerId, holderName, title, player, items, paginated,
rows, syncChannels)` creates a Core-owned inventory. Module code normally uses
`context.createSmartInventory(...)`, which supplies the module id and tracks the returned
inventory for unload.

- `SmartInventoryApi` is the RC2-compatible base contract.
- `SmartInventoryAdvancedApi = SmartInventoryApi.advanced()` adds differential refresh,
  slot/handler updates, interactive providers and per-player sessions.
- All Bukkit inventory operations must run on the Paper main thread.
- Click/drag/shift-click handling and reserved footer slots are managed by the engine.

See [SmartInventory](SMART_INVENTORY.md).

## FileServiceApi and FileObjectApi

```kotlin
val file = files.getYaml("modules/mymodule/config.yml").ensureDefaults()
val value = file.getString("path").ifBlank { "default" }
file.set("path", "new-value").save()
```

Also available: `getJson`, `unloadFolderSafe`, `unloadFolderNoSave`; file objects expose
`reload`, `save`, `ensureDefaults`, `yaml`, `json`, `getString/getInt/getBoolean`, `set`,
`invalidate`. Paths are relative to the Core data folder. `ensureDefaults()` extracts a
bundled resource path from the plugin/module and applies defaults. Saves are direct file
writes, not atomic filesystem transactions. See [File API](FILE_API.md).

## TaskServiceApi

```kotlin
tasks.runSync("name") { /* main thread */ }
tasks.runSyncLater("name", 40L) { /* main thread */ }
tasks.runTimerSync("name", 20L, 200L) { /* main thread */ }
tasks.runAsync("name") { /* async thread */ }
tasks.runAsyncLater("name", Duration.ofSeconds(5)) { }
tasks.runTimerAsync("name", Duration.ofSeconds(30)) { }
tasks.cancel("name")
```

Module code receives a per-module adapter through constructor injection; it adds
diagnostics ownership for task failures. Task cancellation remains explicit (`cancel`).
Timers are identified by name and Core-wide task names should be unique. See
[Task API](TASK_API.md).

## LanguageServiceApi

```kotlin
val text = language.getMessage("mymodule", "en_us", "menu.title", "player" to name)
val lines = language.getMessageList("mymodule", "en_us", "menu.lore")
```

Translation JSON files live at `plugins/LazzEngine/modules/<id>/messages/<lang>.json`
(extracted from jar path `<id>/messages/...`). Resolution order: requested language in the
module, module default language, global requested language, global default language.
`defaultLanguage` comes from `config.yml` (`language-default`, default `pt_br`).
`reloadModule` and `unloadModule` manage module translations. See
[Language API](LANGUAGE_API.md).

## UserServiceApi, UserApi and UserDataProviderApi

```kotlin
val user = users.getLoaded(uuid)
val language = users.getLanguage(uuid)
val all = users.getAll()
```

`UserApi` exposes `uuid`, `loaded`, `getName`, `getLanguage/setLanguage`, typed data
`get/set/has/remove(id)` and `coreGetMsg`. Modules register typed data providers with
`context.registerUserDataProvider(id, dataType, provider)`; the returned closeable removes
the provider and is tracked automatically. `UserDataProviderApi<T>` implements `load(uuid,
global, server)` and `save(user, data, global, server)` with public `DataDocumentApi`
objects. `UserService` loads data asynchronously and saves on unload/shutdown; avoid
blocking the main thread while waiting for user storage.

## DatabaseServiceApi and DataDocument API

`DatabaseServiceApi` abstracts the configured provider (`file`, `memory`, `mongo`,
`mysql`):

```kotlin
if (database.isAvailable()) {
    val collection = database.getCollection("mymodule_records")
    val doc = collection.find(id) ?: database.createDocument(mapOf("value" to 0))
    doc.set("value", 1)
    collection.update(id, doc)
}
```

`DataCollectionApi` supports `find`, `findBy`, `insert`, `update`, `updateById`,
`invalidate`. `DataDocumentApi` exposes typed getters, `getMap`, `getList`, `set`,
`contains`, `remove`, `toMap`, `getObjectId`. Provider configuration is in `database.yml`
(`database.type`, `multi-server`, `collections.global/server`, `mongo.*`, `mysql.*`,
`file.path`). `supportsMultiServer()` is true only for configured Mongo/MySQL multi-server
mode. Database rollback is not provided by module reload rollback; modules own migrations.

`FileService`/`LanguageService` cache lifecycle is managed by the Core. Database
credentials live in `database.yml` and must be protected by server filesystem permissions.

## LogServiceApi and ModuleLogger

`LogServiceApi` has prefixed `info`, `debug`, `warn`, `error`. `LogService` keeps channel
settings in `config.yml` under `log-settings.<key>.verbose` and `.debug`:

- `info` writes when the channel verbose flag is enabled;
- `debug` writes when the channel debug flag is enabled;
- `warn` and `error` always write to the server logger.

A logger entry is not an incident by itself. `context.logger.error(message, throwable)`
also submits the throwable to diagnostics. Avoid reporting the same throwable twice.

## GeoIPServiceApi

```kotlin
val lang = geo.getLanguageByIP(playerIp, "en")
```

Uses the local GeoLite2 database (copied/resolved by `GeoIPService` at startup). The
service is initialized on `@OnEnable`; returns `default` if lookup fails. Do not send
player IPs to external services.

## RestartServiceApi

Read-only state contract for modules:

```kotlin
restart.isRestarting()
restart.isJoinBlocked()
restart.isAutoRestartEnabled()
restart.getNextScheduledRestart()
```

Restart configuration is in `restart.yml` (`enabled`, `times`, timing/action/sounds).
Administrators control it with `/vrestart` and the restart menu. Modules should not start
restarts directly.

## Typed module APIs

A provider module declares a public contract and exports its package:

```kotlin
interface MoneyApi {
    fun balance(uuid: UUID): Int
    companion object { val KEY = moduleApiKey<MoneyApi>("money") }
}
```

Implementation annotated with `@net.lazz.api.service.annotation.ModuleAPI("money")`
implements `ModuleApiProvider<MoneyApi>` and sets `apiKey = MoneyApi.KEY`. The runtime
registers the contract by `apiKey.type` with owner, version and generation. Consumers
must declare the provider as a dependency and resolve via `context.requireService(key)` or
typed lookup. Legacy `ModuleCallable`/`ModuleAPI.call` remains available but deprecated.
See [Dependency Management](DEPENDENCY_MANAGEMENT.md).

## Commands

`ModuleCommand` is a functional interface passed to `registerCommands`. The command DSL
supports `aliases`, `permission`, `subCommandPermissions`, `permissionMessage`,
`permissionMessageUser`, `hideWithoutPermission`, `hideSubCommandsWithoutPermission`,
`messageMode` (`CHAT`/`ACTIONBAR`), `cooldown`, bypass permission, custom cooldown
messages, typed arguments (`STRING`, `INTEGER`, `PLAYER`, `DOUBLE`, `BOOLEAN`) and
`executes` / `executesCtx`. Commands are registered through CommandAPI and unregistered on
disable/unload.
