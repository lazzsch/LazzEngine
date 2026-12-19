# Compatibility

This page records runtime evidence from RC4/RC5 and build checks performed for the prepared
RC6 source. RC6 has not yet been published or validated on a Paper server. This is not a
guarantee of compatibility with untested server implementations or future Minecraft versions.

## Tested matrix

| Component | Version | Status |
|---|---|---|
| Java | Temurin 21.0.13.1 (build); Java 21 required | **Required / tested** |
| Paper | 1.21.8 build 60 | **Tested** (boot, modules, API, hot reload) |
| Paper | 1.21.10 build 130 | **Tested** (primary target; integration scenarios) |
| Purpur | 1.21.10 | **Tested** for RC4 local homologation (boot, VoxyHolograms, diagnostics) |
| LazzEngine API | `net.lazz:lazzengine-api:2.0.0-rc.6` | **Prepared; remote publication pending** |
| Consumer compiled against RC3 | `lazzengine-api:2.0.0-rc.3` | **Tested on RC4 without recompilation** |
| Kotlin | 2.3.20 | Build/test toolchain |
| Gradle | 9.4.1 wrapper | Build/test toolchain |
| Folia | — | **Not supported** |
| Fabric / Forge / NeoForge | — | **Not supported** |
| Velocity / proxy-only | — | **Not a LazzEngine runtime target** |

Modules may declare other Paper plugin dependencies (for example Vault, ShopGUIPlus,
PacketEvents); those plugins must themselves support the chosen Minecraft version.

## Release-candidate policy

`2.0.0-rc.6` is a **prepared pre-release**, not yet published or declared stable. The
repository version is `2.0.0-rc.6`; release-candidate tags use
`v2.0.0-rc.N`. RC2 and RC3 artifacts/tags remain immutable and are not overwritten.

The `production=true` flag in `core/version.txt` guards official Core packaging; it does
**not** mean the release is stable. Stable release status requires separate approval and
evidence.

## Source compatibility

External modules should compile against the public API only:

```kotlin
compileOnly("net.lazz:lazzengine-api:2.0.0-rc.6")
```

Public contracts are additive within the V2 RC line. Existing RC3 modules that do not use
new RC4/RC5 members continue to compile and run. Legacy `core-lib.jar` modules still load,
but new modules should not depend on Core internals.

## Binary compatibility

- The published API jar contains only `net/lazz/api/*` classes.
- RC4 added default/interface members in `ModuleContext`/`ModuleLogger` and new
  `net.lazz.api.diagnostics.*` types.
- RC5 adds `net.lazz.api.module.ModuleMenuButton` and a default
  `ModuleContext.registerMenuButton(...)` member; existing RC4 modules remain compatible.
- A consumer compiled against `2.0.0-rc.3` was tested loading on the RC4 Core and executing
  a command without recompilation.
- `SmartInventoryApi` (RC2) remains unchanged; `SmartInventoryAdvancedApi` was added as an
  optional capability in RC3.
- Removing/changing public contracts is avoided within V2; any future removal requires an
  explicit compatibility decision and version policy.
- Module updates that remove exported packages/classes/methods are rejected while active
  dependents exist.

## Platform limitations

- **Folia:** no region-thread support; the engine assumes the Paper main-thread model.
- **Proxy-only servers:** no Velocity/BungeeCord plugin mode; the restart service can
  transfer players to lobby servers via the configured plugin channels, but LazzEngine
  itself runs on Paper/Purpur.
- **Real-player load:** integration tests were synthetic; TPS/MSPT numbers are not
  player-capacity promises.
- **Graphical menus:** SmartInventory has API/server-side validation, but some menu
  interaction validation remains manual with a connected client.

## Minecraft/Paper updates

Paper API is compiled against `1.21.10-R0.1-SNAPSHOT` with `api-version: 1.21`. 1.21.8 is a
tested compatibility target. Newer Minecraft versions are not claimed until tested in the
isolated integration harness.
