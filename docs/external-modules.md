# External module projects (V2)

LazzEngine is the engine/runtime project. Modules live in their own Gradle projects and
depend on the engine API jar. A module that exposes a public contract has two artifacts:

```
DevMine/
|- engine/LazzEngine/libs/core-lib.jar
|- LazzPvP/
|  |- lazz-pvp-api/      compileOnly contract
|  `- lazz-pvp/          implementation jar installed on the server
`- LazzCombat/
   `- lazz-combat/       compileOnly lazz-pvp-api, depends on LazzPvP
```

At runtime only the implementation jars are installed:

```
plugins/LazzEngine/modules/
|- lazz-pvp.jar
|- lazz-combat.jar
`- lazz-chat.jar
```

## Engine dependency

New modules use the independent public artifact:

```kotlin
repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.pkg.github.com/lazzsch/LazzEngine") {
        credentials {
            username = providers.gradleProperty("gpr.user")
                .orElse(providers.environmentVariable("GITHUB_ACTOR")).orNull
            password = providers.gradleProperty("gpr.key")
                .orElse(providers.environmentVariable("GITHUB_TOKEN")).orNull
        }
    }
}

dependencies {
    compileOnly("net.lazz:lazzengine-api:2.0.0-rc.6")
    compileOnly("io.papermc.paper:paper-api:1.21.10-R0.1-SNAPSHOT")
    implementation(kotlin("stdlib"))
}
```

`libs/core-lib.jar` remains as the legacy artifact for old modules; see
[API_ARTIFACT.md](API_ARTIFACT.md) for credentials and publication details.

For local API artifact generation, use `.\gradlew.bat :api:jar`
(`libs/lazzengine-api.jar`). External projects should resolve the published Maven
artifact rather than committing JARs.

## API and implementation

`lazz-pvp-api`:

```kotlin
package net.lazz.examples.pvp.api

import net.lazz.api.service.moduleApiKey
import java.util.UUID

interface PvpApi {
    fun isInCombat(playerId: UUID): Boolean
    fun markCombat(playerId: UUID, durationMillis: Long)

    companion object {
        val KEY = moduleApiKey<PvpApi>("lazzpvp")
    }
}
```

`lazz-pvp` implementation (the jar also includes the API classes):

```kotlin
@ModuleAPI("lazzpvp")
class PvpService : PvpApi, ModuleApiProvider<PvpApi> {
    override val apiKey = PvpApi.KEY
    // ...
}
```

Descriptor:

```yaml
id: lazzpvp
name: LazzPvP
main: net.lazz.examples.pvp.LazzPvpModule
package: net.lazz.examples.pvp
version: 1.0.0
exports:
  - net.lazz.examples.pvp.api
```

`lazz-combat`:

```yaml
id: lazzcombat
name: LazzCombat
main: net.lazz.examples.combat.LazzCombatModule
package: net.lazz.examples.combat
version: 1.0.0
dependencies:
  - name: lazzpvp
    version: ">=1.0.0 <2.0.0"
    required: true
```

```kotlin
@ModuleDepend("lazzpvp")
class LazzCombatModule(
    context: ModuleContext,
    private val pvp: Provider<PvpApi>
) : AbstractModule(id = "lazzcombat", context = context) {

    override fun onEnable() {
        val api = pvp.get()
        // use api; for reload-safe calls use context.withService(PvpApi::class.java) { ... }
    }
}
```

Imports come from `net.lazz.api.*` (`LazzEngine`, `ModuleContext`, `AbstractModule`,
`ModuleDepend`, `Provider`). Do not import `net.lazz.core.*` in a new module.

## Classloader rule

Do not shade/copy another module's API classes. Do not use `implementation` for an API
artifact; use `compileOnly` in consumers. The engine delegates the provider's exported
package to the provider class loader, which gives both modules one `PvpApi` Class
identity. Two active modules cannot export the same package.

The implementation jar must contain its API classes because the server only installs that
jar. See `examples/lazz-pvp/build.gradle.kts`.

The engine rejects an update that removes an exported package or a public API
class/method while dependents are active.

The old dynamic bridge still exists for compatibility:

```kotlin
ModuleAPI.call("money", "get", uuid)
```

New modules should prefer the typed context lookup:

```kotlin
val money = context.requireService(MoneyApi::class)
```

`ModuleAPI.require(key, consumer)` remains available as a legacy bridge for modules that
still use the old string API infrastructure. See
[Dependency Management](DEPENDENCY_MANAGEMENT.md) and
[Service Catalog](SERVICE_CATALOG.md).
