# Installation

This guide is for server administrators installing **LazzEngine Core**. Developers who
only want to build a module should use the public API artifact instead; see
[API Artifact](API_ARTIFACT.md) and [Getting Started](GETTING_STARTED.md).

## Requirements

| Requirement | Details |
|---|---|
| Java | **21** (tested with Temurin 21.0.13.1) |
| Server | Paper 1.21.8 and Paper 1.21.10 tested; Purpur 1.21.10 tested in RC4 homologation |
| Build tool (optional) | Gradle Wrapper 9.4.1 / Kotlin 2.3.20 for source builds |
| Folia | **Not supported** |
| CommandAPI | Shaded by LazzEngine; no separate CommandAPI installation is required |

Optional plugin integrations discovered at runtime: PacketEvents, Vault, ShopGUIPlus,
AdvancedEnchantments and RoseStacker. Each module declares its own required/optional
plugin dependencies; LazzEngine only enforces them when loading that module.

## Artifact types

Do not confuse the downloadable release assets:

| Artifact | Purpose | Install on server? |
|---|---|---|
| `LazzEngine-2.0.0-rc.6.jar` | Executable Core plugin | **Yes** — place in `plugins/` |
| `lazzengine-api-2.0.0-rc.6.jar` | Public module API binary | No — use as `compileOnly` in module projects |
| `lazzengine-api-2.0.0-rc.6-sources.jar` | API sources | No — IDE/reference |
| `lazzengine-api-2.0.0-rc.6-javadoc.jar` | API Javadoc | No — documentation |
| `libs/core-lib.jar` | Legacy compile artifact for old modules | No — only for legacy module compilation |

Official release:
https://github.com/lazzsch/LazzEngine/releases/tag/v2.0.0-rc.6

The same API binary can be resolved through GitHub Packages:
`net.lazz:lazzengine-api:2.0.0-rc.6` from
https://maven.pkg.github.com/lazzsch/LazzEngine. See [API Artifact](API_ARTIFACT.md).

## Install the Core

1. Stop the server.
2. Back up the existing `plugins/LazzEngine/` directory and the previous engine jar
   outside `plugins/` (for example under `backups/`). Do not keep two LazzEngine jars in
   `plugins/` simultaneously.
3. Remove older LazzEngine plugin jars from `plugins/` if upgrading.
4. Copy `LazzEngine-2.0.0-rc.6.jar` into `plugins/`.
5. Start the server with Java 21.
6. Check that the plugin enabled:

```text
[LazzEngine] Enabling LazzEngine v2.0.0-rc.6
[LazzEngine] [Diagnostics] Started. Discord=false.
[LazzEngine] [Core] LazzEngine started successfully.
```

If modules are installed, check module health from the console:

```text
lazz modules health
lazz diagnostics status
```

## First initialization

LazzEngine creates the engine data directory at `plugins/LazzEngine/`:

```text
plugins/LazzEngine/
|- config.yml          # core-debug, log channel verbosity/debug, language-default
|- database.yml        # file | memory | mongo | mysql provider configuration
|- restart.yml         # scheduled restart times, countdown, final action, sounds
|- diagnostics.yml     # RC4 diagnostics, server identity, alerts, Discord destinations
|- modules.yml         # module enable state
|- messages/           # core JSON translations (en_us.json, pt_br.json)
|- modules/            # installed module jars
|- module-backups/     # automatic update/rollback backups
|- diagnostics/
|  |- incidents/       # JSONL incident segments
|  `- exports/         # sanitized incident report exports
|- data/               # default FILE database path
`- GeoLite2-Country.mmdb (copied/resolved by GeoIPService)
```

Exact files depend on enabled services and modules. Keep `config.yml`, `database.yml`,
`restart.yml`, `diagnostics.yml`, `modules.yml`, `modules/` and `data/` when upgrading.

## Install and enable modules

1. Place the module implementation jar in `plugins/LazzEngine/modules/`.
2. Start/load the module. New modules are discovered on startup; `modules.yml` stores the
   persisted enable state. Modules not yet present in `modules.yml` are added with
   `enabled: false` and can be loaded/enabled with commands.
3. Example:

```text
lazz modules load mymodule
lazz modules enable mymodule
lazz modules diagnose mymodule
```

Installed module implementation jars must contain their own exported API classes. Do not
install separate API jars for modules; only the module implementation jar is loaded as a
module.

## Configuration

- Engine-wide behavior: [Configuration](CONFIGURATION.md)
- Diagnostics identity, alerts and Discord: [Configuration](CONFIGURATION.md) and
  [Discord Integration](DISCORD_INTEGRATION.md)
- Service log channels: `config.yml` → `log-settings.<service>.verbose/debug`

Do not commit webhook URLs or credentials. Use environment variables referenced by
`webhook-env` in `diagnostics.yml`.

## Update and migration

### Updating the Core

1. Stop the server.
2. Back up the old plugin jar and `plugins/LazzEngine/` outside `plugins/`.
3. Remove the old `LazzEngine-<old-version>.jar` from `plugins/`.
4. Copy the new `LazzEngine-<version>.jar` into `plugins/`.
5. Start the server; check Core startup, module health and diagnostics.

### Updating a module without restarting (SAFE)

1. Place the new jar beside the active one with `.pending` suffix:

```text
plugins/LazzEngine/modules/<id>.jar.pending
```

2. Inspect the plan and run the update:

```text
lazz modules reload-plan <id>
lazz modules update <id>
```

The Core validates the pending jar, checks dependency/version constraints and exported API
compatibility, backs up the current jar, then unloads dependents, swaps the jar, loads the
new generation, restores state and verifies. On failure it restores the previous jar and
reloads the old generation. See [Hot Reload](HOT_RELOAD.md).

### Backup notes

- Automatic module backups are kept in `plugins/LazzEngine/module-backups/`.
- Diagnostics settings edited through the config menu create `diagnostics.yml.bak`.
- Rollback restores jars and engine state snapshots, **not** committed database
  transactions or external side effects. Modules own data migrations.

## Installing from source (optional)

```powershell
.\gradlew.bat :core:build
```

`production=true` in `core/version.txt` is required for official Core packaging. See
[Build and Release](BUILD_AND_RELEASE.md) for tests, API artifacts, workflows and
checksums.

## Security notes

- Run the server with a supported Java 21 runtime and restrict access to the plugins data
  folder.
- Grant diagnostics and module permissions only to trusted staff.
- Keep Discord webhooks in environment variables or protected configuration.
- Diagnostics sanitization is best-effort and does not guarantee detection of every secret
  in arbitrary text.
