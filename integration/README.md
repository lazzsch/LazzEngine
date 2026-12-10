# Isolated Paper integration environment

This directory is a test harness, not a production server. It builds non-production
module jars and drives real Paper 1.21.8/1.21.10 servers. Server jars and worlds live in
`.integration/` (gitignored).

## Safety

- No existing server directory or production configuration is modified.
- `:core:build`, `:core:jar` and `:core:shadowJar` remain blocked by
  `production=false`.
- `:core:integrationTestJar` is a separate, explicitly non-production artifact written
  under `core/build/integration-test/`. It is never installed into a production folder.

## Build

```powershell
.\gradlew.bat :core:test
.\gradlew.bat :core:integrationTestJar
cd examples
..\gradlew.bat build
cd ..\integration
..\gradlew.bat build
```

## Paper setup

Download the tested Paper builds:

- 1.21.8 build 60:
  `https://fill-data.papermc.io/v1/objects/8de7c52c3b02403503d16fac58003f1efef7dd7a0256786843927fa92ee57f1e/paper-1.21.8-60.jar`
- 1.21.10 build 130:
  `https://fill-data.papermc.io/v1/objects/158703f75a26f842ea656b3dc6d75bf3d1ec176b97a2c36384d0b80b3871af53/paper-1.21.10-130.jar`

Create `.integration/paper-<version>/`, place the jar as `paper-<version>.jar`, accept
the EULA, and copy:

```
plugins/LazzEngine.jar
plugins/LazzEngine/modules.yml
plugins/LazzEngine/modules/*.jar
```

The modules used by the harness:

- examples: `lazzpvp`, `lazzcombat`, `lazzranking`, `lazzarena`, `lazzchat`,
  `lazzapisample` (API-only)
- integration: `lazzprobe`, `lazzt` (transitive), `lazzoptional`, `lazzmetrics`,
  `lazzpersist` (module-owned H2 persistence), `lazzrc3` (compiled against the extracted
  RC.3 API jar)
- diagnostics: `lazzapitest` in the API-only sample generates warning/error/critical,
  repeated, command-failure, task-failure and health-check scenarios
- update artifacts: `.integration/artifacts/lazz-pvp-v1.jar`, `v2`, `bad-api`,
  `bad-enable`, `bad-disable`, `bad-onload`

The API-only sample is compiled against `libs/lazzengine-api.jar`; it must not import
`net.lazz.core.*`.

## Run

```powershell
node integration/harness.mjs --version 1.21.10 --scenario boot
node integration/harness.mjs --version 1.21.10 --scenario hotreload
node integration/harness.mjs --version 1.21.10 --scenario failures
node integration/harness.mjs --version 1.21.10 --scenario diagnostics
node integration/harness.mjs --version 1.21.10 --scenario discord
node integration/harness.mjs --version 1.21.10 --scenario statepolicy
node integration/harness.mjs --version 1.21.10 --scenario activity
node integration/harness.mjs --version 1.21.10 --scenario persistence
node integration/harness.mjs --version 1.21.10 --scenario rollbackfail
node integration/harness.mjs --version 1.21.10 --scenario reentrant
node integration/harness.mjs --version 1.21.10 --scenario cycles --cycles 100
```

Logs are written to `.integration/logs/`. The harness waits for `Done`, sends commands,
and uses `say <token>` markers to synchronize console output.

## Scenarios

- `boot`: health, API identity, tag/status, diagnostics.
- `hotreload`: v1 -> v2 via `lazzpvp.jar.pending`, verify dependent versions and
  independent LazzChat generation.
- `failures`: corrupted JAR, binary-incompatible API, onLoad/onEnable exceptions,
  concurrent reload, quiesce timeout, state restore failure. SHA-256 is compared before
  and after.
- `statepolicy`: `BEST_EFFORT` export failure continues; `STRICT` export failure aborts
  before unload and is recorded as `FAILED`; recovery reload succeeds.
- `activity`: force-loads chunks, spawns tagged entities and reloads the provider graph;
  verifies tracked resource cleanup, chunk-ticket release and command re-registration.
- `persistence`: module-owned H2 transactions, idempotent merge, failed transaction
  rollback, and reload verification without replay.
- `rollbackfail`: corrupts the captured backup during an `onEnable`-failing update;
  expects `ROLLBACK_FAILED`, a responsive server and affected modules marked `FAILED`.
- `diagnostics`: reports warning/error/critical, 100 repeats, managed command/task
  failures and a degraded/recovered health check; verifies grouping, persistence,
  ownership and admin actions.
- `discord`: starts a local HTTP mock, routes an error through a webhook destination,
  verifies duplicate recurrence is not re-sent and a manual test is delivered.
- `reentrant`: triggers a nested lifecycle request from a real module `onDisable`
  callback and asserts the request is rejected while the outer reload succeeds.
- `cycles`: repeated reloads with heap/metaspace/classloader/thread diagnostics every 10
  (or 100 for 1000) cycles. `GC.run` is diagnostic only.

The probe module is a test consumer, not an engine feature. It is built against the
public `lazz-pvp-api` and uses the typed registry.
