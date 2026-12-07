# Test Report

Date: 2026-12-03
Branch: `feature/lazzengine-v2`
Environment: Windows 11, JDK 21.0.13.1 (Temurin), Gradle 9.4.1, Kotlin 2.3.20.

## 1. Summary

| Suite | Result |
|---|---|
| `:core:compileKotlin` | PASS |
| `:core:test` | PASS - 58 tests, 56 executed, 2 opt-in skipped, 0 failures |
| Opt-in GC + stress suite | PASS - 3/3 |
| Examples build (`examples/build`) | PASS - 6 projects |
| `:core:coreLibJar` | PASS |
| `:api:jar` | PASS - no `net.lazz.core.*` entries |
| API-only sample (`lazz-api-sample`) on Paper 1.21.10 | PASS - commands, native services, state restore |
| Paper 1.21.8 isolated server | PASS - boot, modules, API, hot reload v1 -> v2 |
| Paper 1.21.10 isolated server | PASS - boot, modules, API, hot reload, failures, rollback |
| API state policy (BEST_EFFORT / STRICT) on Paper | PASS - BEST_EFFORT continues, STRICT aborts before unload and records `FAILED` |
| Activity reload (chunks + entities + commands) on Paper | PASS - tracked resources released on unload, command re-registered |
| Module-owned persistence demo | PASS - transactions commit/rollback, reload verifies without replay |
| Rollback failure (corrupted backup) on Paper | PASS - `ROLLBACK_FAILED`, server responsive, affected modules `FAILED` |
| 10 hot-reload cycles on Paper 1.21.10 | PASS - 10/10 |
| 100 hot-reload cycles on Paper 1.21.10 | PASS - 100/100 |
| 1000 hot-reload cycles on Paper 1.21.10 | PASS - 1000/1000 |
| 1.21.8 failure/rollback suite | PASS - 2 rollbacks, 5 successes, 1 concurrent rejection |
| Full `:core:build` / `shadowJar` | BLOCKED by `production=false` (guard preserved) |
| `:core:integrationTestJar` (explicit non-production) | PASS |

## 2. Unit tests

### Dependency graph (`ModuleDependencyGraphTest`, 11)
- required/optional/transitive dependencies
- version compatibility
- cycles and duplicate exports
- SAFE / ISOLATED plans
- inactive broken module does not block an unrelated reload
- 300-module chain

### Versioning (`SemanticVersionTest`, 4)
- parse/order/pre-release
- exact/range/caret/tilde/disjunction constraints
- required and optional version checks

### Class loaders (`ModuleClassLoaderTest` 4, `ModuleClassLoaderCycleTest` 3)
- real compiled provider/consumer jars
- consumer sees the provider's exact API `Class`
- private classes isolated
- duplicate exported package rejected
- engine reflection cache does not retain module classes
- 100 consecutive loader generations
- 1000 consecutive loader generations (opt-in)
- WeakReference GC probe (opt-in): 50/50 loaders collected

### Services (`ModuleServiceRegistryTest`, 8)
- typed registration/require/removal
- second owner cannot hijack
- dependent enforcement
- quiesce waits for leases
- retired service hidden but lease tracked
- snapshot metadata
- non-public contract rejected

### Lifecycle (`ModuleLifecycleTest`, 4)
### Resources (`ModuleResourceRegistryTest`, 3)
### State snapshots (`ModuleStateSnapshotTest`, 6)
### Descriptor/JAR (`ModuleJarReaderTest`, 6, `ExampleJarValidationTest`, 1)
### Path safety (`ModulePathSafetyTest`, 2)
### Compatibility/backups/files (`ApiCompatibilityCheckerTest` 3, `ModuleBackupStoreTest` 1, `ModuleFileOpsTest` 1)

## 3. Paper 1.21.8 validation

Isolated server: `paper-1.21.8-60.jar`, Java 21, no production server touched.
Mods: LazzPvP v1, LazzCombat, LazzRanking, LazzArena, LazzChat, provider probe,
transitive probe, optional probe, metrics probe.

Observed:

- 9 modules loaded and enabled.
- `PROBE api=net.lazz.examples.pvp.api.PvpApi ... sameIdentity=true version=v1`.
- `lazzprobe tag` / `status` used the API successfully.
- `lazzchat` remained ENABLED generation 1 across a LazzPvP update.
- LazzPvP updated to v2: `Last reload: SUCCESS in 2814ms`.
- Probe, Combat, Ranking, Arena were reloaded; Chat was not.
- Probe state counter restored (`PROBE state restored counter=1`).
- Failure suite also executed on 1.21.8: corrupted/incompatible/onLoad/onEnable,
  concurrent reload, quiesce timeout and state restore failure behaved as on 1.21.10.
- Server did not restart.

## 4. Paper 1.21.10 validation

Initial failure found: CommandAPI **11.2.0** (`PaperNMS_1_21_R6`) threw `VerifyError`
against Paper 1.21.10. Fixed by upgrading to CommandAPI **12.1.0**, which loaded
`PaperNMS_1_21_R6` on both 1.21.8 and 1.21.10.

Hot reload:

- v1 -> v2 success, probe returned `version=v2`, `sameIdentity=true`.
- LazzChat generation stayed 1; LazzPvP reached generation 2.
- State snapshot restored after reload.
- Reload recorded `SUCCESS in ~2.9s` after batching command removal/enable.

Failure/rollback scenarios (Paper 1.21.10):

| Scenario | Result | Artifact hash unchanged |
|---|---|---|
| Corrupted JAR | rejected before unload | yes |
| Binary-incompatible API (missing method) | rejected before unload | yes |
| Exception in `onLoad` | rolled back | yes |
| Exception in `onEnable` | rolled back | yes |
| Missing required dependency | modules blocked, server stable, optional module still enabled | n/a |
| Optional dependency absent | optional module enabled with `pvpPresent=false` | n/a |
| Exception in `onDisable` | logged and recorded as a resource error; runtime still unloaded so the broken version can be updated away | n/a |
| Quiesce timeout (20s lease) | reload rejected after ~15s | yes |
| State restore exception | reload succeeded, restore error logged | n/a |
| Simultaneous reloads | second request rejected as already processing | n/a |
| Rollback failure (corrupted backup) | `ROLLBACK_FAILED`; server responsive, affected modules `FAILED` | n/a |

The hashes were compared before and after each failed update; the restored JAR bytes
match the previous artifact.

## 4.1 Public API artifact and runtime scenarios (Paper 1.21.10)

### API-only module (`lazz-api-sample`)

Compiled against `libs/lazzengine-api.jar` only (no `net.lazz.core.*` imports):

- Boot: `API sample enabled via LazzEngine`, 10/10 modules enabled.
- Typed API service resolved: `sample=api-sample-ok`.
- Native service contracts injected: `FileServiceApi`, `TaskServiceApi`, `UserServiceApi`.
- `lazzapisample` command worked before and after a hot reload.
- State round trip logged `API sample restore <snapshot-id> {sample=ok}`.
- The API jar contains **0** `net.lazz.core.*` entries and **53** `net.lazz.api.*` entries.

### State policies

| Policy | Action | Result |
|---|---|---|
| `BEST_EFFORT` | export throws | error logged, reload continues, generation advanced |
| `STRICT` | export throws | reload aborted **before unload**, generation unchanged, command still served, history `FAILED` |
| `STRICT` | restore throws | new generation unloaded, previous jar restored, snapshot applied once, history `ROLLED_BACK` |
| recovery | markers removed | reload succeeds |

Snapshot IDs are applied once per module; a repeated restore of the same snapshot ID is
skipped to avoid duplicate inventory/reward/session operations.

### Activity (chunks, entities, commands)

The probe force-loaded 25 chunks and spawned 8 tagged armor stands, then
`lazzpvp` + dependents were reloaded:

- before reload: `tagged=8`, force-loaded chunks present, command registered;
- unload closed the tracked `activity-session` resource: entities removed and chunk
  tickets released;
- after reload: `tagged=0`, tracked chunks `0`, command re-registered and usable;
- the reloaded module recreated the activity (`tagged=8`) and cleanup removed all 8;
- MSPT average before/after: ~7.5 ms / ~3.2 ms (no reload spike beyond the normal
  CommandAPI datapack phase).

### Module-owned persistence

`lazzpersist` opens its own H2 database and manages its own transactions:

- `add tx1 10`, `add tx2 5`, idempotent `add tx1 10` -> `count=2 sum=15`;
- intentional failing transaction rolled back -> still `count=2 sum=15`;
- reload closed the module connection, reopened it, and verified the database
  (`Persistence restore verified count=2 sum=15`);
- no transaction was replayed; `Resources: persistence-connection` was released on unload.

### Rollback failure

A backup JAR was corrupted while an `onEnable`-failing update was in flight:

- `Rollback FAILED for lazzpvp: ... Invalid jar ... zip END header not found`;
- reload history recorded `ROLLBACK_FAILED`;
- the engine stayed responsive (`lazz modules health` and diagnostics answered);
- affected modules were marked `FAILED` instead of pretending to be healthy;
- the server did not crash or restart.

## 5. Memory / hot-reload cycles (Paper 1.21.10)

Harness: `integration/harness.mjs`, no players, flat world, 1 GB heap.

After 100 successful reloads:

- Engine reload history: `SUCCESS=100`.
- Average engine-recorded reload: **2875 ms**, max **3040 ms** (includes two Paper
  datapack reloads caused by CommandAPI registration/unregistration).
- Heap after diagnostic full GC: **~230 MB** (start ~314 MB).
- Metaspace: **134 -> 137 MB**.
- Loaded classes: ~29.6k -> ~29.8k with no monotonic growth.
- Threads: 51-55 (stable; a thread-pool regression was found and fixed).
- `VM.classloader_stats` after GC: **10 ModuleClassLoader rows at every checkpoint**
  (10, 20, ..., 100), i.e. only the active generation plus one stable auxiliary.
- No duplicate listeners/commands were observed in module diagnostics.
- An intentional `onDisable` exception was logged and recorded as a module resource
  error; the runtime was still unloaded, allowing the broken version to be updated
  away (1.21.8 run). The update result is not silently discarded: diagnostics expose
  `Last resource error`.

After 1000 successful reloads (opt-in run completed):

- Engine history for the last 100: `SUCCESS=100`.
- Average of the last 100 reloads: **2977 ms**, max **3056 ms**.
- Heap after diagnostic full GC: **238 MB**.
- Metaspace: **137 MB**.
- Loaded classes: **29,521**, identical at the 500/600/700/800/1000 checkpoints.
- Threads: **55**.
- `VM.classloader_stats`: **9 ModuleClassLoader rows** after GC (one per active module).
- Paper log: **0 ERROR lines** for the whole 1000-cycle run.
- The server was stopped only after all cycles completed.

The diagnostic `GC.run` was used only at measurement checkpoints, never as a production
remedy.

Final RC rerun with `2.0.0-rc.1` and all 11 modules enabled (API sample + persistence
included):

- 100/100 reloads `SUCCESS`; reload average **2851 ms**, max **3014 ms**.
- Final heap (after diagnostic GC) **227 MB**, metaspace **141 MB**, loaded classes
  30,482, threads 54-58.
- `VM.classloader_stats`: **11 `ModuleClassLoader` rows** at the final checkpoint
  (one per active module), no generation accumulation.
- Paper log: **0 real ERROR lines** (histogram class names containing "Error" excluded).
- Paper 1.21.8 boot and v1 -> v2 hot reload also passed with the same 11 modules.

## 6. Performance measurements

See `docs/BENCHMARKS.md` for the full table. Key live numbers:

- Synthetic (no players), idle TPS: 19.9-20.0.
- Tick-time average: ~6-10 ms.
- p95: ~0.6-1.5 ms; p99: ~200-260 ms due to GC/datapack reload spikes.
- Reload window: ~2.9 s average for LazzPvP + 6 dependents.
- LazzChat remained enabled and served during the reload.

These are **synthetic, no-player** numbers. They are not player-capacity claims.

## 7. Not executed / limitations

- Real players and production load.
- Rollback failure caused by an OS-locked/immutable file (a corrupted backup was
  reproduced; filesystem permission failures were not).
- Database schema migration; the persistence demo covers module-owned transactions, not
  engine-managed schema changes.
- Folia.
- A full server restart-free update of a module that changes its command tree while
  players are online (no client was connected).

## 8. Reproduce

```powershell
.\gradlew.bat :core:test
.\gradlew.bat :core:integrationTestJar
cd examples; ..\gradlew.bat build
cd ..\integration; ..\gradlew.bat build
node integration/harness.mjs --version 1.21.10 --scenario boot
node integration/harness.mjs --version 1.21.10 --scenario hotreload
node integration/harness.mjs --version 1.21.10 --scenario failures
node integration/harness.mjs --version 1.21.10 --scenario statepolicy
node integration/harness.mjs --version 1.21.10 --scenario activity
node integration/harness.mjs --version 1.21.10 --scenario persistence
node integration/harness.mjs --version 1.21.10 --scenario rollbackfail
node integration/harness.mjs --version 1.21.10 --scenario cycles --cycles 100
```

The Paper jars and server directories live under `.integration/` (gitignored). See
`integration/README.md`.
