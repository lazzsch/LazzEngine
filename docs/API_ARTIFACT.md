# LazzEngine public API artifact

## Why

`core-lib.jar` is the legacy compile artifact for modules written against the V1/V2
Core internals. It still works, but it exposes implementation classes. New external
modules should compile against the independent **`lazzengine-api`** artifact instead.

Native services remain inside the Core:

```
core (implementation)
├── database
├── file
├── geo
├── language
├── log
├── module
├── restart
├── smartinventory
├── task
└── user

lazzengine-api (contracts only)
└── net.lazz.api.*
```

The Core depends on `:api`; the API never depends on the Core. API contracts are loaded
by the LazzEngine plugin loader, so modules and the Core see the same `Class` identity.

## Build / publish

```powershell
.\gradlew.bat :api:jar
.\gradlew.bat :api:publishToMavenLocal
```

The jar is written to `libs/lazzengine-api.jar`. The Maven coordinates are:

```text
net.lazz:lazzengine-api:2.0.0-rc.1
```

## External module dependency

```kotlin
repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    mavenLocal() // or your private Maven repository
}

dependencies {
    compileOnly("net.lazz:lazzengine-api:2.0.0-rc.1")
    compileOnly("io.papermc.paper:paper-api:1.21.10-R0.1-SNAPSHOT")
    implementation(kotlin("stdlib"))
}
```

Do not bundle `lazzengine-api` or another module's API in the module jar. The engine
class loader treats `net.lazz.api.*` as parent-first.

## Minimal module

```kotlin
class ExampleModule(
    engine: LazzEngine,
    context: ModuleContext
) : AbstractModule("example", context) {

    override fun onEnable() {
        registerCommands(ModuleCommand { registry ->
            registry.command("example") {
                executesCtx { ctx -> ctx.sender.sendMessage("ok") }
            }
        })
    }
}
```

The descriptor is unchanged (`module-example.yml`).

## Native service contracts

The API exposes contracts for the native services that remain in the Core:

- `FileServiceApi`
- `UserServiceApi`
- `TaskServiceApi`
- `LanguageServiceApi`
- `DatabaseServiceApi`
- `LogServiceApi`
- `GeoIPServiceApi`
- `RestartServiceApi`
- `SmartInventoryServiceApi`
- `ModuleServiceApi`

They are resolved through constructor injection exactly like before:

```kotlin
class ExampleModule(
    engine: LazzEngine,
    context: ModuleContext,
    private val files: FileServiceApi,
    private val tasks: TaskServiceApi
) : AbstractModule("example", context)
```

The concrete services (`FileService`, `UserService`, ...) stay in the Core. Their
lifecycle is owned by the Core and is **not** affected by module unload/reload. A module
must never close a native service; it only closes resources it registered through
`ModuleContext.trackResource`.

## Typed module APIs

```kotlin
interface MyApi {
    fun value(): String
    companion object { val KEY = moduleApiKey<MyApi>("my-module") }
}

@ModuleAPI("my-module")
class MyService : MyApi, ModuleApiProvider<MyApi> {
    override val apiKey = MyApi.KEY
    override fun value() = "ok"
}
```

Consumers resolve with `context.requireService(MyApi::class)` or
`ModuleAPI.require(MyApi.KEY, consumer = ...)` (legacy bridge). The implementation jar
must contain its own API classes and declare `exports:` for the public package.

## State policy

`StatefulModule` supports:

- `STRICT` (default): export/restore failures abort the reload and trigger rollback.
- `BEST_EFFORT`: failures are logged and the module continues.

Snapshots are loader-independent and carry a stable `id`; the engine does not apply the
same snapshot twice to the same module (prevents duplicate inventory/reward/session
restoration). Modules must still make their own operations idempotent where external
transactions are involved.

## Compatibility

- `core-lib.jar` remains available for legacy modules. It now embeds the API classes so
  old modules still compile, but new modules must use `lazzengine-api`.
- Core internals (`net.lazz.core.*`) are not part of the public API.
- The `net.lazz.api.*` namespace is parent-first and must never be shaded into a module.
