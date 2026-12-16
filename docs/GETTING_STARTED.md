# Getting Started: Build Your First Module

This tutorial creates an external LazzEngine module that uses the public API only. It
demonstrates commands, services, listeners, tasks, a SmartInventory menu, translations,
diagnostics and an exported module API.

## 1. Prerequisites

- JDK 21
- Gradle (or a Gradle wrapper)
- Access to GitHub Packages with a token that has `read:packages`
- A test Paper 1.21.8/1.21.10 server with the LazzEngine Core jar installed

Credentials must remain outside version control. See
[API Artifact](API_ARTIFACT.md) for details.

## 2. Project layout

```text
hello-world/
|- settings.gradle.kts
|- build.gradle.kts
`- src/main/
   |- kotlin/dev/example/helloworld/HelloWorldModule.kt
   `- resources/
      |- module-helloworld.yml
      |- helloworld/config.yml
      |- helloworld/messages/en_us.json
      `- helloworld/messages/pt_br.json
```

`settings.gradle.kts`:

```kotlin
rootProject.name = "hello-world"
```

`build.gradle.kts`:

```kotlin
plugins {
    kotlin("jvm") version "2.3.20"
}

group = "dev.example"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.pkg.github.com/lazzsch/LazzEngine") {
        credentials {
            username = providers.gradleProperty("gpr.user")
                .orElse(providers.environmentVariable("GITHUB_ACTOR"))
                .orNull
            password = providers.gradleProperty("gpr.key")
                .orElse(providers.environmentVariable("GITHUB_TOKEN"))
                .orNull
        }
    }
}

dependencies {
    compileOnly("net.lazz:lazzengine-api:2.0.0-rc.4")
    compileOnly("io.papermc.paper:paper-api:1.21.10-R0.1-SNAPSHOT")
    implementation(kotlin("stdlib"))
}

kotlin {
    jvmToolchain(21)
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}
```

Store `gpr.user` / `gpr.key` in `~/.gradle/gradle.properties` or set `GITHUB_ACTOR` /
`GITHUB_TOKEN` in the environment. Do not commit them.

## 3. Descriptor

`src/main/resources/module-helloworld.yml`:

```yaml
id: helloworld
name: HelloWorld
main: dev.example.helloworld.HelloWorldModule
package: dev.example.helloworld
version: 1.0.0
```

Rules and optional fields are documented in
[Dependency Management](DEPENDENCY_MANAGEMENT.md).

## 4. Module class (Kotlin)

```kotlin
package dev.example.helloworld

import net.lazz.api.LazzEngine
import net.lazz.api.command.ModuleCommand
import net.lazz.api.diagnostics.HealthCheckResult
import net.lazz.api.service.FileServiceApi
import net.lazz.api.service.LanguageServiceApi
import net.lazz.api.service.TaskServiceApi
import net.lazz.api.module.AbstractModule
import net.lazz.api.module.ModuleContext
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.inventory.ItemStack
import java.time.Duration

class HelloWorldModule(
    private val lazzEngine: LazzEngine,
    context: ModuleContext,
    private val files: FileServiceApi,
    private val tasks: TaskServiceApi,
    private val language: LanguageServiceApi
) : AbstractModule(id = "helloworld", context = context) {

    override fun onEnable() {
        val config = files.getYaml("modules/helloworld/config.yml").ensureDefaults()
        val greeting = config.getString("greeting").ifBlank { "Hello" }

        registerPermissions("helloworld.use")
        registerListeners(object : Listener {
            @EventHandler
            fun onJoin(event: PlayerJoinEvent) {
                event.player.sendMessage("$greeting, ${event.player.name}!")
            }
        })

        registerCommands(ModuleCommand { registry ->
            registry.command("hello") {
                permission = "helloworld.use"
                executesCtx { ctx ->
                    val text = language.getMessage(
                        "helloworld",
                        "en_us",
                        "hello.greeting",
                        "player" to ctx.sender.name
                    )
                    ctx.sender.sendMessage(text)
                }
            }

            registry.command("hellomenu") {
                permission = "helloworld.use"
                executesCtx { ctx ->
                    val player = ctx.sender as? Player
                        ?: return@executesCtx
                    openMenu(player)
                }
            }
        })

        tasks.runTimerSync("helloworld-heartbeat", 20L, 20L * 60L) {
            context.logger.debug("HelloWorld heartbeat")
        }

        context.diagnostics.reportHealth(
            service = "HelloWorld",
            status = net.lazz.api.diagnostics.HealthStatus.HEALTHY,
            message = "HelloWorld enabled"
        )
        context.diagnostics.registerHealthCheck(
            id = "helloworld-health",
            interval = Duration.ofSeconds(30)
        ) {
            HealthCheckResult.healthy("ok")
        }

        context.logger.info("HelloWorld enabled on ${lazzEngine.plugin.name}")
    }

    override fun onDisable() {
        tasks.cancel("helloworld-heartbeat")
        context.logger.info("HelloWorld disabled")
    }

    private fun openMenu(player: Player) {
        val menu = context.createSmartInventory(
            holderName = "helloworld-menu",
            title = "HelloWorld",
            player = player,
            rows = 3,
            syncChannels = setOf("helloworld")
        )
        menu.setCustomItem(13, ItemStack(Material.PAPER)) {
            player.sendMessage("You clicked the HelloWorld item.")
        }
        menu.open()
    }
}
```

Resource examples:

`src/main/resources/helloworld/config.yml`:

```yaml
greeting: "Hello"
```

`src/main/resources/helloworld/messages/en_us.json`:

```json
{
  "hello": {
    "greeting": "Hello, {player}!"
  }
}
```

Module resources use the module id as a top-level folder in the jar. They are extracted
to `plugins/LazzEngine/modules/helloworld/` on first load and loaded by the File and
Language services.

## 5. Java version

A Java module follows the same descriptor and resource layout, with source under
`src/main/java`. The Kotlin Gradle plugin can compile Java sources in the same project.

```java
package dev.example.helloworld;

import net.lazz.api.LazzEngine;
import net.lazz.api.diagnostics.DiagnosticSeverity;
import net.lazz.api.diagnostics.HealthStatus;
import net.lazz.api.module.AbstractModule;
import net.lazz.api.module.ModuleContext;
import net.lazz.api.service.FileServiceApi;
import net.lazz.api.service.TaskServiceApi;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import kotlin.Unit;

public final class HelloWorldJavaModule extends AbstractModule implements Listener {

    private final FileServiceApi files;
    private final TaskServiceApi tasks;

    public HelloWorldJavaModule(
        LazzEngine engine,
        ModuleContext context,
        FileServiceApi files,
        TaskServiceApi tasks
    ) {
        super("helloworld", context);
        this.files = files;
        this.tasks = tasks;
    }

    @Override
    public void onEnable() {
        files.getYaml("modules/helloworld/config.yml").ensureDefaults(false);
        registerListeners(this);
        registerCommands(registry -> registry.command("hellojava", builder -> {
            builder.setPermission("helloworld.use");
            builder.executesCtx(ctx -> {
                ctx.getSender().sendMessage("Hello from Java!");
                return Unit.INSTANCE;
            });
            return Unit.INSTANCE;
        }));
        getContext().getDiagnostics().error(
            "HelloWorldJava started",
            "HelloWorldJava",
            "onEnable",
            null,
            java.util.Map.of()
        );
        getContext().getDiagnostics().reportHealth(
            "HelloWorldJava",
            HealthStatus.HEALTHY,
            "ready",
            java.util.Map.of(),
            getId()
        );
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        player.sendMessage("Hello, " + player.getName() + "!");
    }
}
```

Java/Kotlin command DSL signatures are Kotlin function types. In Java, return
`kotlin.Unit.INSTANCE` from Kotlin function-type lambdas as shown. For large Java modules,
using the legacy `core-lib.jar` command helpers is possible, but new modules should prefer
the public API.

## 6. Use injected native services

The engine injects contracts from `net.lazz.api.service`:

```kotlin
class ServiceExample(
    private val files: FileServiceApi,
    private val tasks: TaskServiceApi,
    private val language: LanguageServiceApi
)
```

You can also resolve through the context:

```kotlin
val files = context.requireService(FileServiceApi::class)
val optional = context.getServiceOrNull(FileServiceApi::class)
```

For services that may reload, prefer a lease:

```kotlin
val value = context.withService(SomeModuleApi::class.java) { api -> api.read() }
```

Do not cache a module service reference across a reload without a lease.

## 7. Export your own module API

Put the contract in an API package and declare it in `exports`:

```kotlin
package dev.example.helloworld.api

import net.lazz.api.service.moduleApiKey

interface HelloApi {
    fun greet(name: String): String

    companion object {
        val KEY = moduleApiKey<HelloApi>("helloworld")
    }
}
```

Implementation service:

```kotlin
@net.lazz.api.service.annotation.ModuleAPI("helloworld")
class HelloService : HelloApi, net.lazz.api.service.ModuleApiProvider<HelloApi> {
    override val apiKey = HelloApi.KEY
    override fun greet(name: String) = "Hello, $name!"
}
```

Descriptor:

```yaml
exports:
  - dev.example.helloworld.api
```

Another module declares the dependency and resolves the typed contract:

```kotlin
val hello = context.requireService(HelloApi::class)
val message = hello.greet(player.name)
```

The provider jar must contain its API classes. Consumers must not shade the API package.
See [Dependency Management](DEPENDENCY_MANAGEMENT.md).

## 8. Diagnostics and resource cleanup

```kotlin
try {
    doWork()
} catch (failure: Throwable) {
    context.diagnostics.error(
        message = "HelloWorld work failed",
        service = "HelloWorker",
        operation = "doWork",
        throwable = failure
    )
    throw failure
}
```

Track listeners, tasks, executors and closeables so unload can release them:

```kotlin
registerListeners(MyListener())
trackTask(bukkitTask)
trackExecutor(executor)
trackResource("http-client") { client.close() }
```

For tasks scheduled through `TaskServiceApi`, cancel by name in `onDisable`; the module
task adapter adds diagnostics ownership but does not cancel task names automatically.
Health checks registered through `context.diagnostics` are automatically tracked and
removed on unload.

## 9. Build and install

```powershell
.\gradlew.bat build
```

Copy the produced implementation jar to:

```text
plugins/LazzEngine/modules/helloworld.jar
```

Start the server, or run:

```text
lazz modules load helloworld
lazz modules enable helloworld
lazz modules diagnose helloworld
lazz diagnostics status
```

Test in game/console:

```text
/hello
/hellomenu
```

After changing the jar, place it as `helloworld.jar.pending` and use:

```text
lazz modules reload-plan helloworld
lazz modules update helloworld
```

See [Hot Reload](HOT_RELOAD.md) and [Module Lifecycle](MODULE_LIFECYCLE.md) for what can
and cannot be safely reloaded.

The Kotlin and Java examples in this guide were compiled against the published
`lazzengine-api:2.0.0-rc.4` contract (local artifact with the same SHA-256 as the release
asset) during the RC4 documentation review. They do not import `net.lazz.core.*`.
