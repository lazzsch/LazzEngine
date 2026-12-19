# LazzEngine

**A modular Minecraft development engine built for scalable, maintainable and service-driven server applications.**

*Build powerful Minecraft modules with a shared runtime, reusable services, advanced administrative tools and native diagnostics.*

[![Version](https://img.shields.io/badge/version-2.0.0--rc.6-orange)](https://github.com/lazzsch/LazzEngine/releases/tag/v2.0.0-rc.6)
[![Java](https://img.shields.io/badge/Java-21-blue)](https://adoptium.net/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3.20-purple)](https://kotlinlang.org/)
[![Gradle](https://img.shields.io/badge/Gradle-9.4.1-02303A)](https://gradle.org/)
[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.8%20%7C%201.21.10-green)](https://www.minecraft.net/)
[![Paper](https://img.shields.io/badge/Paper-1.21.8%20%7C%201.21.10-white)](https://papermc.io/)
[![Public API](https://img.shields.io/badge/API-net.lazz%3Alazzengine--api-blue)](docs/API_ARTIFACT.md)
[![GitHub Packages](https://img.shields.io/badge/GitHub%20Packages-net.lazz-blueviolet)](https://github.com/lazzsch/LazzEngine/packages)
[![Release](https://img.shields.io/github/v/release/lazzsch/LazzEngine?include_prereleases&label=release)](https://github.com/lazzsch/LazzEngine/releases/tag/v2.0.0-rc.6)
[![Release workflow](https://github.com/lazzsch/LazzEngine/actions/workflows/release-engine.yml/badge.svg?branch=feature/lazzengine-v2)](https://github.com/lazzsch/LazzEngine/actions/workflows/release-engine.yml)
[![Publish API](https://github.com/lazzsch/LazzEngine/actions/workflows/publish-api.yml/badge.svg?branch=feature/lazzengine-v2)](https://github.com/lazzsch/LazzEngine/actions/workflows/publish-api.yml)
[![Tests](https://img.shields.io/badge/tests-116%20registered%20%7C%200%20failures-brightgreen)](docs/TEST_REPORT.md)
[![Build](https://img.shields.io/badge/build-passing-brightgreen)](docs/BUILD_AND_RELEASE.md)

**English** | [Português (Brasil)](README.pt-BR.md)

**Overview** · [Features](#features) · [Architecture](#architecture) · [Installation](#installation) · [Module Development](#module-development) · [Services](#native-services-and-public-contracts) · [Documentation](#documentation)

---

## Overview

LazzEngine is a **modular runtime for Minecraft servers** maintained by VoxyGames. It is
not a single-purpose utility plugin. It is the infrastructure layer on which independent
modules are built, compiled and distributed.

The Core owns the shared runtime: service discovery, module lifecycle, dependency
resolution, class loaders, commands, resources, inventory rendering, language files,
tasks, storage, logging, health monitoring and diagnostics. External modules depend only
on the published `lazzengine-api` contracts and are installed as jars in
`plugins/LazzEngine/modules/`.

LazzEngine does **not** replace Minecraft, Paper or the JVM. It runs as a Paper plugin and
uses Paper's server lifecycle and APIs.

The root Gradle build includes only `:core` and `:api`. External modules are developed as
independent Gradle projects; the root `modules/` directory is retained as legacy source
snapshots and is not built as part of the engine.

### Plugin vs. external module

| Traditional plugin | LazzEngine external module |
|---|---|
| Usually owns its own commands, config, tasks and services | Uses engine-owned command, config, task, logging and resource APIs |
| Each plugin reimplements scheduling, menus, storage and language handling | Reuses the shared native services |
| Updates require server restarts in most deployments | Supports validated SAFE hot reload and rollback |
| Cross-plugin integration is loosely coupled and fragile | Typed contracts, dependency graph and explicit exported packages |
| Errors are logged independently | Native diagnostics, grouping, health and optional alerts |
| Compile dependency includes the full server plugin | Compile-only dependency on `net.lazz:lazzengine-api` |

### Runtime model

- **Shared runtime:** modules run inside one engine-managed lifecycle.
- **Isolation:** every module generation receives its own `ModuleClassLoader`.
- **Controlled sharing:** only packages declared in `exports` are delegated to the
  provider module, preserving a single `Class` identity for API contracts.
- **Typed services:** contracts are keyed by `Class<?>`, with owner, version, generation,
  state, dependent checks and reload leases.
- **Lifecycle:** explicit state machine for load, enable, disable, unload and reload.
- **Resources:** listeners, tasks, executors, inventories, health checks and other
  closeables are tracked by the engine.
- **Operations:** validated hot reload, backups, optional state snapshots and rollback.
- **Administration:** modules, services, logs, tasks, restarts, health and diagnostics
  are available from commands and SmartInventory menus.
- **Diagnostics:** RC4 adds native incidents, grouping, persistence, health checks,
  in-game alerts and Discord Webhooks.

## Features

### Modular runtime

- Jar discovery with `module-<id>.yml` descriptors.
- `AbstractModule` / `Module` lifecycle with `onLoad`, `onEnable`, `onDisable`.
- Required, optional, versioned and plugin dependencies.
- Topological load/unload order, cycle detection and duplicate-export rejection.
- Explicit lifecycle states with failure history and generation counters.
- Per-module resource registry with reverse-order cleanup.
- SAFE reload, ISOLATED reload, pending-jar updates and backup rollback.
- Stateful reload snapshots with `STRICT` and `BEST_EFFORT` policies.
- No universal claim that arbitrary module code is reload-safe: modules must release
  resources and avoid unsafe static state.

### Public API

- Independent Gradle module `:api`, published as
  `net.lazz:lazzengine-api:2.0.0-rc.6`.
- Contracts for modules, commands, native services, SmartInventory and diagnostics.
- No Core implementation classes in the public jar.
- `compileOnly` consumption; the server supplies the implementation.
- Binary/source compatibility for existing RC3 consumers.

### Native services

Database, diagnostics, file, geo, language, log, module, restart, SmartInventory, task and
user services. See [Service Catalog](docs/SERVICE_CATALOG.md).

### SmartInventory (RC3)

- `SmartInventoryApi` for compatible creation, providers and controls.
- Additive `SmartInventoryAdvancedApi` for dynamic, in-place rendering.
- Slot diffing avoids unnecessary reopen and full inventory resync.
- Interactive keyed providers, batched slot/handler updates and navigation sessions.
- Refresh modes: `AUTO`, `IN_PLACE`, `REOPEN`.
- See [SmartInventory](docs/SMART_INVENTORY.md).

### Lazz Diagnostics (RC4)

- Native incident service with fingerprint grouping and occurrence counts.
- Automatic capture for managed modules, services, commands, tasks, events, providers and
  logger throwables.
- Manual module reporting through `context.diagnostics`.
- JSONL persistence, retention, export, sanitized reports and statistics.
- Health states, active off-thread checks, in-game alerts and optional Discord Webhooks.
- See [Lazz Diagnostics](docs/DIAGNOSTICS.md) and
  [Diagnostics API](docs/DIAGNOSTICS_API.md).

### Administration

- `/lazz modules` / `/lm` for module runtime operations.
- `/lazz diagnostics` for incidents, health, Discord and settings.
- `/vrestart` for scheduled restarts.
- SmartInventory-based module, service, task, restart and diagnostics menus.
- Permission-separated viewing, management, export, Discord and configuration access.

## Architecture

```mermaid
flowchart TB
    Server["Minecraft / Paper"] --> Core["LazzEngine Core"]
    Core --> Bootstrap["Bootstrap, ServiceScanner and Core Services"]
    Core --> Runtime["Module Runtime"]

    subgraph Runtime["Module Runtime"]
        Scanner["Descriptor Scanner"]
        Graph["Dependency Graph"]
        Lifecycle["Lifecycle State Machine"]
        Loaders["Per-module ModuleClassLoader"]
        Resources["Resource Registry"]
        Reload["SAFE Reload / Rollback"]
        Typed["Typed Service Registry"]
        Shared["Shared API Registry"]
    end

    Core --> Native["Native Services"]
    subgraph Native["Native Services"]
        DB["Database"]
        File["File"]
        Lang["Language"]
        Task["Task"]
        Log["Log"]
        Smart["SmartInventory"]
        User["User"]
        Restart["Restart"]
        ModuleService["Module Service"]
        Diag["Diagnostics"]
        Geo["GeoIP"]
    end

    Native --> API["Public API: net.lazz.api.*"]
    Runtime --> API
    API -. compileOnly .-> Modules["External Modules"]
    Modules --> Loaders
    Loaders --> ModuleJars["plugins/LazzEngine/modules/*.jar"]

    Admin["Administrative Interfaces"] --> Commands["Commands and SmartInventory menus"]
    Commands --> Runtime
    Commands --> Native
```

### Dependency direction

```text
External module  --compileOnly-->  lazzengine-api
External module  --runtime----->  LazzEngine Core (provided by Paper)
Core             --implements-->  lazzengine-api
Core             --uses-------->  Paper API, Kotlin, CommandAPI (shaded)
```

External modules **must not** import `net.lazz.core.*`. Core internals are not a public
contract. Modules that expose APIs to other modules publish their own API artifact and
declare exported packages; see [Dependency Management](docs/DEPENDENCY_MANAGEMENT.md).

### Class loader isolation

A module loader resolves:

1. already loaded classes;
2. exported packages of declared dependencies from the owning module loader;
3. parent-first platform/API namespaces (`java.*`, `kotlin.*`, `org.bukkit.*`,
   `io.papermc.*`, `net.lazz.api.*`, `net.lazz.core.*`, shaded engine namespaces);
4. child-first classes from the module jar;
5. parent loader fallback.

Two active modules cannot export the same package. Duplicate class identity, `ClassCast`
and linkage problems are prevented by closing and unloading dependents before a provider
replacement. See [Classloader Architecture](docs/CLASSLOADER_ARCHITECTURE.md).

### Startup and unload

1. Core bootstraps file/log configuration and scans native `@Service` classes.
2. Native `@OnLoad` hooks run; `@OnEnable` starts services; module manager discovers and
   loads modules in dependency order.
3. Module `onLoad`/`onEnable` run on the Paper main thread with typed services and
   tracked resources.
4. Disable/unload stops module callbacks, closes tracked resources, unregisters commands
   and services, releases shared API ownership and closes the module class loader.
5. Reload wraps the unload/load sequence in validation, quiescence, backup, state
   snapshot, verification and rollback.

See [Architecture](docs/ARCHITECTURE.md), [Module Lifecycle](docs/MODULE_LIFECYCLE.md) and
[Hot Reload](docs/HOT_RELOAD.md).

## Installation

**Administrators install the Core; developers depend on the API.**

Requirements:

- Java 21
- Paper 1.21.8 or 1.21.10 (tested), or Purpur 1.21.10 (tested for RC4)
- No Folia support

Download the latest release:

https://github.com/lazzsch/LazzEngine/releases

Place the Core plugin jar in `plugins/`:

```text
plugins/LazzEngine-2.0.0-rc.6.jar
```

Start the server once. LazzEngine creates:

```text
plugins/LazzEngine/
|- config.yml
|- database.yml
|- diagnostics.yml
|- restart.yml
|- modules.yml
|- messages/
|- modules/
|  `- <module-id>.jar
|- module-backups/
`- diagnostics/
   |- incidents/
   `- exports/
```

Install a module by placing its jar in `plugins/LazzEngine/modules/` and enabling it in
`modules.yml` or with `/lazz modules load <id>` and `/lazz modules enable <id>`.

Do not install `core-lib.jar`, `lazzengine-api.jar` or sources/Javadoc artifacts as
server plugins. They are development artifacts.

See [Installation](docs/INSTALLATION.md) for backup, update and migration procedures.

## Module Development

A module is a standalone Gradle project compiled against the public API.

```kotlin
plugins {
    kotlin("jvm") version "2.3.20"
}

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

kotlin { jvmToolchain(21) }
```

Descriptor `src/main/resources/module-helloworld.yml`:

```yaml
id: helloworld
name: HelloWorld
main: dev.example.helloworld.HelloWorldModule
package: dev.example.helloworld
version: 1.0.0
```

Module class:

```kotlin
package dev.example.helloworld

import net.lazz.api.command.ModuleCommand
import net.lazz.api.module.AbstractModule
import net.lazz.api.module.ModuleContext

class HelloWorldModule(
    context: ModuleContext
) : AbstractModule(id = "helloworld", context = context) {

    override fun onEnable() {
        registerPermissions("helloworld.use")
        registerCommands(ModuleCommand { registry ->
            registry.command("hello") {
                permission = "helloworld.use"
                executesCtx { ctx ->
                    ctx.sender.sendMessage("Hello from LazzEngine!")
                }
            }
        })
        context.logger.info("HelloWorld enabled")
        context.diagnostics.info("HelloWorld ready", service = "HelloWorld")
    }
}
```

Build the jar and install it in `plugins/LazzEngine/modules/helloworld.jar`.

Full tutorial (Kotlin and Java): [Getting Started](docs/GETTING_STARTED.md).

## Native Services and Public Contracts

Access native contracts through constructor injection or `ModuleContext`:

```kotlin
val files = context.requireService(net.lazz.api.service.FileServiceApi::class)
val tasks = context.requireService(net.lazz.api.service.TaskServiceApi::class)
```

For calls that may overlap with a provider hot reload, use a generation lease:

```kotlin
val result = context.withService(SomeModuleApi::class.java) { api ->
    api.query()
}
```

| Service | Public contract(s) | Responsibility |
|---|---|---|
| Engine surface | `LazzEngine`, `ModuleManager` | Core access, service lookup, module status |
| Module context | `ModuleContext`, `AbstractModule`, `ModuleLogger` | Module lifecycle, resources, commands, services |
| Diagnostics | `DiagnosticsApi` and `net.lazz.api.diagnostics.*` | Incidents, health, events, statistics |
| SmartInventory | `SmartInventoryServiceApi`, `SmartInventoryApi`, `SmartInventoryAdvancedApi` | Menus, providers, dynamic rendering, sessions |
| File | `FileServiceApi`, `FileObjectApi` | YAML/JSON module and engine files |
| Task | `TaskServiceApi` | Sync/async/delayed/repeating tasks |
| Language | `LanguageServiceApi` | JSON translations, fallback and placeholders |
| User | `UserServiceApi`, `UserApi`, `UserDataProviderApi` | Loaded users, language, per-module user data |
| Database | `DatabaseServiceApi`, `DataCollectionApi`, `DataDocumentApi` | File/memory/MongoDB/MySQL provider abstraction |
| Log | `LogServiceApi`, `ModuleLogger` | Prefixed logs with channel controls |
| GeoIP | `GeoIPServiceApi` | Local country-based language lookup |
| Restart | `RestartServiceApi` | Scheduled restart state and configuration |
| Module API | `ModuleApiKey`, `ModuleApiProvider`, `@ModuleAPI` | Typed inter-module contracts |
| Commands | `CommandRegistry`, `ModuleCommand`, `CommandContext` | Managed module commands |

Complete catalog with operations, threading rules and examples:
[Service Catalog](docs/SERVICE_CATALOG.md).

## SmartInventory (RC3)

SmartInventory is the native menu framework. RC3 introduced differential in-place
rendering:

```kotlin
val inventory = context.createSmartInventory(
    holderName = "example-menu",
    title = "Example",
    player = player,
    paginated = true,
    rows = 6,
    syncChannels = setOf("example")
)

val advanced = inventory.advanced()
    ?: error("LazzEngine RC.3 or newer is required")

advanced.setInteractiveItemsProvider {
    listOf(
        SmartInventoryEntry("counter", createCounterItem(count)) { event ->
            count++
            advanced.updateItems()
        }
    )
}

advanced.open()
```

- `updateItems()` re-evaluates providers and applies a slot diff.
- `updateSlots { slot(...); clear(...) }` batches mutations.
- `setHandler`, `removeHandler`, `clearHandlers` replace behavior without touching items.
- `refresh(AUTO)` updates compatible views in place and reopens only when structure/title
  changes. `IN_PLACE` refuses a reopen; `REOPEN` requests a fresh view.
- `session.navigate`, `replace`, `back`, `close` manage screen history.
- Server-thread rules and reserved slots are documented in
  [SmartInventory](docs/SMART_INVENTORY.md).

## Lazz Diagnostics (RC4)

```kotlin
try {
    renderer.update(hologram)
} catch (failure: Throwable) {
    context.diagnostics.error(
        message = "Failed to update hologram",
        service = "HologramRenderer",
        operation = "updateHologram",
        throwable = failure,
        attributes = mapOf("hologramId" to hologramId)
    )
    throw failure
}
```

Manual health report and active check:

```kotlin
context.diagnostics.reportHealth(
    service = "HologramRenderer",
    status = HealthStatus.DEGRADED,
    message = "Packet rendering temporarily unavailable"
)

context.diagnostics.registerHealthCheck(
    id = "renderer-health",
    interval = Duration.ofSeconds(30),
    timeout = Duration.ofSeconds(5)
) {
    if (rendererReady) HealthCheckResult.healthy()
    else HealthCheckResult.degraded("Renderer warming up")
}
```

### Severity

| Severity | Use | Discord default |
|---|---|---|
| `DEBUG` | Developer diagnostics | Never |
| `INFO` | Informational / recovery | Optional |
| `WARNING` | Degraded but operational | Optional |
| `ERROR` | Operation failed | Yes |
| `CRITICAL` | Essential capability or stability compromised | Yes |

### Incident status

`OPEN`, `ACKNOWLEDGED`, `INVESTIGATING`, `RESOLVED`, `SUPPRESSED`. Administrative status
is independent from operational health. Resolving an incident does not report the module
as healthy; a healthy check does not resolve the incident.

### Capture boundaries

Automatic capture covers code executed through LazzEngine-managed mechanisms: module and
service lifecycle, managed commands, managed tasks, event bus callbacks, SmartInventory
providers and module logger throwables. Code running on a module's own raw thread,
unmanaged Bukkit listener or third-party callback must report manually with
`context.diagnostics.error(..., throwable = ex)`.

Persistence is asynchronous, bounded and best-effort: normal shutdown flushes queued
writes; an abrupt JVM crash can lose updates still queued in memory, and a partial final
JSONL line is skipped on replay.

See [Lazz Diagnostics](docs/DIAGNOSTICS.md),
[Diagnostics API](docs/DIAGNOSTICS_API.md) and
[Health Monitoring](docs/HEALTH_MONITORING.md).

## Discord Integration

Discord is optional. Local incidents and health work with `discord.enabled: false`.

1. Create webhook URLs in Discord.
2. Export them as environment variables (never commit real URLs):

```powershell
$env:LAZZ_DISCORD_CRITICAL_WEBHOOK = "https://discord.com/api/webhooks/..."
$env:LAZZ_DISCORD_ERRORS_WEBHOOK   = "https://discord.com/api/webhooks/..."
$env:LAZZ_DISCORD_WARNINGS_WEBHOOK = "https://discord.com/api/webhooks/..."
```

3. Configure `plugins/LazzEngine/diagnostics.yml` and reload:

```yaml
diagnostics:
  discord:
    enabled: true
    username: "LazzEngine Diagnostics"
    message-updates:
      enabled: true
      interval-seconds: 60
    destinations:
      critical:
        enabled: true
        webhook-env: "LAZZ_DISCORD_CRITICAL_WEBHOOK"
        severities: [CRITICAL]
      errors:
        enabled: true
        webhook-env: "LAZZ_DISCORD_ERRORS_WEBHOOK"
        severities: [ERROR]
```

Features: multiple destinations, severity/module/service filters, rate limits, bounded
queue, retries, backoff, HTTP 429 handling, circuit breaker, optional PATCH updates of the
original message, and summaries when updates are unavailable. `allowed_mentions` is empty
by default. See [Discord Integration](docs/DISCORD_INTEGRATION.md).

## Administration

Core commands:

```text
/lazz modules list|info|load|unload|reload|update|rollback|dependencies|diagnose|reload-plan|health
/lazz diagnostics status|list|view|acknowledge|investigate|resolve|suppress|reopen|export|discord|reload|menu
/vrestart [menu|start|now|reload]
/lm <legacy module aliases>
```

Permission groups:

- `lazzengine.modules`, `module.load`, `module.unload`, `module.enable`,
  `module.disable`, `module.reload`, `module.update`, `module.rollback`, `module.info`,
  `module.services`, `module.all`
- `lazzengine.restart`
- `lazzengine.diagnostics.all`, `.view`, `.logs`, `.details`, `.manage`, `.resolve`,
  `.suppress`, `.export`, `.discord`, `.config`, `.notify`

See [Commands](docs/COMMANDS.md) and [Configuration](docs/CONFIGURATION.md).

## Compatibility

| Platform | Status |
|---|---|
| Java 21 | Required and tested |
| Paper 1.21.8 | Tested (RC4) |
| Paper 1.21.10 | Primary compile/test target |
| Purpur 1.21.10 | Tested in local RC4 homologation |
| RC3-compiled consumers | Tested on RC4 without recompilation |
| Folia | Not supported |

RC4 is a **release candidate / pre-release**, not a stable release. Binary compatibility
is preserved for the public API surface; see [Compatibility](docs/COMPATIBILITY.md).

## Testing and Benchmarks

- **116 tests registered**, **112 executed** in the standard suite, **4 opt-in skipped**,
  **0 failures**.
- Opt-in load suite executed separately.
- Paper 1.21.8 and 1.21.10 integration scenarios, Discord local HTTP mock, persistence,
  health checks and hot reload.
- Public API verification and independent Maven resolution validated in the publish
  workflow.

Synthetic load results (not player-capacity claims):

| Scenario | Result |
|---|---:|
| 10,000 distinct incidents | 13,122 ms; p95 1.508 µs |
| 100,000 repeated occurrences | 2,969 ms; p95 32 µs; one grouped incident |
| 16,000 concurrent module reports | 223 ms |
| JSONL 10,000-record replay | 151 ms; ~7.64 MB; 0 drops |

See [Test Report](docs/TEST_REPORT.md) and [Benchmarks](docs/BENCHMARKS.md).

## VoxyGames Ecosystem

**VoxyHolograms** is an external module built on LazzEngine:

- holograms rendered with PacketEvents;
- interactive editor and customizable hotbar;
- SmartInventory menus;
- Language API;
- Diagnostics API and health reporting;
- public module API.

VoxyHolograms is developed and released in its own project and is not bundled in this
repository. Version 0.2.0, compiled against RC3, was verified loading on RC4 without
recompilation.

Future ecosystem projects mentioned in planning (not shipped as part of LazzEngine):
VoxyNPCs, VoxyMobs, VoxyRegions, VoxyDayZ, LazzProxyEngine, distributed infrastructure
and a reusable Interactive Editor Service. These are roadmap items, not current features.

## Roadmap

| Milestone | Delivered |
|---|---|
| **RC2** | Public `lazzengine-api` distribution, Maven publishing, typed native service contracts |
| **RC3** | SmartInventory differential in-place rendering, `SmartInventoryAdvancedApi`, sessions |
| **RC4** | Native Diagnostics, incidents, health monitoring, in-game alerts, Discord Webhooks |

Planned/exploratory (no dates committed):

- Interactive Editor Service and reusable editing tools.
- Distributed diagnostics/communication and proxy integration.
- Further observability and metrics.
- Optional stable API loader / LIVE_SWAP research (not shipped).

## Security and Reliability

- Module class loaders isolate private dependencies; shared APIs require explicit exports.
- Lifecycle transitions are validated; failed modules are isolated and exposed to
  diagnostics.
- Reloads validate artifacts, preserve backups and attempt rollback on failure.
- Discord and local health checks run off the main thread; notification queues are bounded.
- Sanitization masks common credential and personal-data patterns before persistence and
  delivery.
- Limitations: sanitization is best-effort; automatic capture is limited to managed
  boundaries; pending writes may be lost on abrupt crash; hot reload depends on module
  hygiene; graphical menu validation is still partly manual.

## Screenshots

Real screenshots are not yet committed. The planned capture list and required filenames
are documented in [docs/assets/README.md](docs/assets/README.md). No placeholder or broken
images are embedded in this README.

## Contributing and Support

- Report bugs and request features through the repository issue tracker:
  https://github.com/lazzsch/LazzEngine/issues
- Include the LazzEngine version, Paper/Purpur version, Java version, module versions and
  sanitized logs. Never attach real webhook URLs, tokens, passwords or private player data.
- Use the module development guides when publishing external modules.
- No private contact addresses are published here.
- **License:** no license file is currently present in this repository; do not assume a
  license or redistribution right. Licensing is not changed by this documentation.

## Documentation

| Document | Description |
|---|---|
| [Installation](docs/INSTALLATION.md) | Server requirements, artifact types, install, update, backup |
| [Getting Started](docs/GETTING_STARTED.md) | Complete external module tutorial (Kotlin + Java) |
| [Architecture](docs/ARCHITECTURE.md) | Runtime, services, modules, concurrency and memory rules |
| [Service Catalog](docs/SERVICE_CATALOG.md) | Every public service contract and operation |
| [Module Development](docs/MODULE_DEVELOPMENT.md) | Module project, injection, resources, lifecycle |
| [Module Lifecycle](docs/MODULE_LIFECYCLE.md) | States, callbacks, reload, rollback and cleanup |
| [Dependency Management](docs/DEPENDENCY_MANAGEMENT.md) | Descriptors, versions, graph, exports and plugins |
| [Classloader Architecture](docs/CLASSLOADER_ARCHITECTURE.md) | Loader order, API sharing and generations |
| [Hot Reload](docs/HOT_RELOAD.md) | SAFE/ISOLATED plans, update and rollback |
| [SmartInventory](docs/SMART_INVENTORY.md) | Dynamic menus, providers, sessions and refresh modes |
| [SmartInventory Migration](docs/SMART_INVENTORY_MIGRATION.md) | Migrating custom refresh workarounds |
| [Language API](docs/LANGUAGE_API.md) | JSON translations, fallback and placeholders |
| [Task API](docs/TASK_API.md) | Sync/async tasks, delays, periods, cancellation |
| [File API](docs/FILE_API.md) | YAML/JSON files, defaults, reload and save |
| [Diagnostics](docs/DIAGNOSTICS.md) | Incidents, persistence, alerts and admin center |
| [Diagnostics API](docs/DIAGNOSTICS_API.md) | Kotlin/Java contracts, events and ownership |
| [Health Monitoring](docs/HEALTH_MONITORING.md) | States, checks, timeouts and recovery |
| [Discord Integration](docs/DISCORD_INTEGRATION.md) | Webhooks, routing, retries, updates |
| [Configuration](docs/CONFIGURATION.md) | Engine config files and server identity |
| [Commands](docs/COMMANDS.md) | Command and permission reference |
| [Compatibility](docs/COMPATIBILITY.md) | Tested versions and release-candidate policy |
| [Build and Release](docs/BUILD_AND_RELEASE.md) | Gradle, workflows, tags, packages and checksums |
| [API Artifact](docs/API_ARTIFACT.md) | Maven dependency, credentials and publication |
| [API Publishing](docs/API_PUBLISHING.md) | Maintainer publishing workflow and caches |
| [RC4 release notes](docs/RC4_RELEASE.md) | Published RC4 pre-release scope and compatibility |
| [Troubleshooting](docs/TROUBLESHOOTING.md) | Common failures and diagnostics |
| [Test Report](docs/TEST_REPORT.md) | Test inventories and evidence |
| [Benchmarks](docs/BENCHMARKS.md) | Measured planner, reload and diagnostics results |
| [Changelog](CHANGELOG.md) | Version history |
