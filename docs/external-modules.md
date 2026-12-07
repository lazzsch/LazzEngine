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
}

dependencies {
    compileOnly("net.lazz:lazzengine-api:2.0.0-rc.1")
    compileOnly("io.papermc.paper:paper-api:1.21.10-R0.1-SNAPSHOT")
    implementation(kotlin("stdlib"))
}
```

`libs/core-lib.jar` remains as the legacy artifact for old modules; see
`docs/API_ARTIFACT.md`.

Generate/refresh the engine API jar:

```powershell
.\gradlew.bat :core:coreLibJar
```

## API and implementation

`lazz-pvp-api`:

```kotlin
package net.lazz.examples.pvp.api

import net.lazz.core.services.module.api.moduleApiKey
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
    plugin: Core,
    private val pvp: Provider<PvpApi>
) : AbstractModule(plugin, "lazzcombat") {

    override fun onEnable() {
        val api = pvp.get()
        // use api
    }
}
```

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

New modules should prefer:

```kotlin
val money = ModuleAPI.require(MoneyApi.KEY, consumer = "shop")
```
