# Benchmarks

Date: 2026-12-03
Environment: Windows 11, JDK 21.0.13.1 (Temurin), Gradle 9.4.1, Kotlin 2.3.20.
Paper: 1.21.10 build 130 (also 1.21.8 build 60 for compatibility).
Server: 1 GB heap, flat world, no players.

These are real measurements from this machine. They are **not** production capacity
claims and **not** player-scale extrapolations.

## 1. Dependency planner (synthetic unit benchmark)

`ModuleDependencyPlannerBenchmarkTest`, warm-up included.

| Modules | Topological order | Reload plan (SAFE) | Graph validation |
|---:|---:|---:|---:|
| 10 | 0.03 ms | 0.15 ms | 0.05 ms |
| 50 | 0.06 ms | 0.48 ms | 0.04 ms |
| 100 | 0.10 ms | 1.72 ms | 0.08 ms |
| 300 | 0.28 ms | 11.48 ms | 0.11 ms |

Run-to-run variance is significant on a desktop JVM. These are planner costs only.

## 2. Class-loader churn (JVM unit test)

| Scenario | Time | Result |
|---|---:|---|
| 100 loader generations | 0.204 s | no engine-owned references |
| 1000 loader generations | 0.808 s | all closed, registry empty |
| WeakReference probe (50 loaders) | 1.484 s | 50/50 collected |

## 3. Paper hot reload (live, no players)

100 reloads of `lazzpvp` with LazzCombat, LazzRanking, LazzArena, LazzProbe,
LazzTransitive and LazzOptional dependent; LazzChat/LazzMetrics independent.

| Metric | Result |
|---|---:|
| Reloads | 100/100 SUCCESS |
| Average engine reload | **2875 ms** |
| Max engine reload | **3040 ms** |
| 1.21.8 single reload (same graph) | **2814 ms** |
| Final RC rerun (`2.0.0-rc.1`, 11 modules) | **2851 ms average / 3014 ms max** |
| Reloads causing server restart | 0 |
| Independent module LazzChat | remained ENABLED generation 1 |
| Probe state restore | counter preserved |

The reload window includes:

- quiesce check,
- command removal batch (one CommandAPI datapack reload),
- unload of 7 modules and class loader close,
- load of 7 modules,
- batched enable/registration (one CommandAPI datapack reload),
- state restore and verification.

The two Paper datapack reloads account for a large part of the ~2.9 s. This is a
CommandAPI/Paper cost, not dependency planning.

## 4. Live server health during cycles (no players)

| Cycle checkpoint | TPS | MSPT avg | p95 | p99 | Heap (before GC) | Metaspace | Threads |
|---:|---:|---:|---:|---:|---:|---:|---:|
| 10 | 19.9 | 7.08 | 1.00 | 216.65 | 349 MB | 135 MB | 52 |
| 20 | 20.0 | 6.82 | 0.84 | 212.95 | 252 MB | 135 MB | 51 |
| 30 | 20.0 | 6.67 | 0.83 | 205.05 | 288 MB | 136 MB | 51 |
| 40 | 20.0 | 6.59 | 0.81 | 207.70 | 290 MB | 136 MB | 51 |
| 50 | 20.0 | 6.56 | 0.89 | 211.32 | 341 MB | 136 MB | 51 |
| 60 | 20.0 | 6.60 | 0.86 | 209.84 | 356 MB | 136 MB | 51 |
| 70 | 20.0 | 6.60 | 0.76 | 214.39 | 417 MB | 136 MB | 51 |
| 80 | 20.0 | 6.54 | 1.01 | 210.13 | 428 MB | 137 MB | 51 |
| 90 | 20.0 | 6.16 | 0.65 | 191.30 | 256 MB | 137 MB | 51 |
| 100 | 20.0 | 6.28 | 0.66 | 207.23 | 464 MB | 137 MB | 55 |

After diagnostic full GC at the last checkpoint:

- heap used **~230 MB**,
- metaspace **137 MB**,
- `VM.classloader_stats`: **10 ModuleClassLoader rows** at every checkpoint 10..100,
  stable (9 active modules + one stable auxiliary), no growth with cycles,
- no orphan listener/command/task count growth observed in module diagnostics.

During the opt-in 1000-cycle run, the 400-cycle checkpoint was also stable:

- heap after diagnostic GC **232 MB**,
- ModuleClassLoader rows **9**,
- threads **55**,
- last-100 reload average **2895 ms**, max **2991 ms**.

Final RC rerun (`2.0.0-rc.1`, 11 modules, 100 cycles):

- reload average **2851 ms**, max **3014 ms**;
- heap after diagnostic GC **227 MB**, metaspace **141 MB**, threads 54-58;
- **11** `ModuleClassLoader` rows at the final checkpoint;
- **0** real ERROR lines.

The p99 values are dominated by GC and Paper datapack reloads; p95 remains ~1 ms at
idle with no players. Do not read these as player-capacity numbers.

## 5. Activity reload (force-loaded chunks + entities)

Scenario: 25 force-loaded chunks, 8 tagged armor stands, probe module tracking the
chunks/entities as a module resource, then a `lazzpvp` + dependent reload.

| Point | Chunks loaded | Tagged entities | MSPT avg |
|---|---:|---:|---:|
| activity created | 81 | 8 | 7.51 |
| after reload | 0 | 0 | 3.18 |
| activity recreated | 81 | 8 | 1.37 |

- Unload closed the tracked `activity-session`: entities removed and chunk tickets
  released; no orphan chunks or entities remained.
- The reloaded module re-registered its command and recreated the same activity.
- No reload spike beyond the normal CommandAPI datapack phases was observed.

## 6. Startup

- Paper 1.21.8 from launch to `Done`: ~15.1 s (includes Paper remap and world creation).
- Paper 1.21.10 from launch to `Done`: ~10.6-11.2 s.
- LazzEngine module system ready after `Done`: ~2-5 s (9 modules).
- Engine service scan: ~300-410 ms.

Startup is dominated by Paper/plugin remapping and world generation, not the module
planner.

## 7. 1000 cycles

The opt-in 1000-cycle run **completed successfully**:

- 1000/1000 reloads success, 0 ERROR lines in the Paper log.
- Last-100 average **2977 ms**, max **3056 ms**.
- After diagnostic GC: heap **238 MB**, metaspace **137 MB**, threads **55**,
  loaded classes **29,521**, `ModuleClassLoader` rows **9**.
- The 500/600/700/800/1000 checkpoints showed the same loaded-class count and
  9 class-loader rows, i.e. no generation accumulation.

The diagnostic `GC.run` was used only at measurement checkpoints, never as a production
remedy.

## 8. Diagnostics overhead (measured)

Primitive unit benchmarks (`DiagnosticsPerformanceTest`, JDK 21, desktop):

| Operation | 10,000 calls |
|---|---:|
| Fingerprint + stack normalization | **290 ms** (~29 µs/call) |
| Message sanitization (secrets/UUID/IP/path) | **255 ms** (~26 µs/call) |

Live Paper 1.21.10, no players, API/health/incident scenario:

| Point | TPS | MSPT avg | p95 | p99 | Threads |
|---|---:|---:|---:|---:|---:|
| Before incident run | 19.4 | 4.77 | 3.69 | 175.85 | 65 |
| After 100 repeats + health + Discord disabled | 19.9-20.0 | 0.33 | 0.80 | 2.29 | 61 |

The 100-repeat burst produced one grouped incident with 100 occurrences. Persistence and
notification work occur on dedicated daemon threads. These are synthetic numbers, not
player-capacity claims.

### Infrastructure load tests (opt-in `-Dlazz.load.test=true`)

Production capture/grouping/query code with a mocked Core shell:

| Scenario | Result |
|---|---|
| 10,000 distinct incidents | 13,284 ms total; p50 1,271 µs, p95 1,599 µs, p99 2,109 µs |
| 100,000 repeated occurrences | 2,961 ms total; p95 33 µs; still 1 incident |
| 16,000 reports from 8 concurrent module identities | 223 ms |
| Administrative queries during load | 29 query loops; service stayed responsive |
| Heap after load | ~221 MB in the test JVM |

JSONL repository:

| Scenario | Result |
|---|---:|
| 10,000 records written under bounded queue | 1,697 ms |
| Replay of 10,000 records | 151 ms |
| Storage growth | 7,641,120 bytes (~764 B/record) |
| Queue drops / write failures | 0 / 0 |

Additional queue saturation is covered by the dispatcher test: 300 rapid notifications
against a 256-slot queue drop excess messages instead of growing memory.

## 9. Not measured

- Real players, production worlds, production plugins.
- Folia.
- Network/database-heavy modules.
- Cross-version API binary compatibility beyond the two tested Paper builds.
- Rollback failure under OS-level file locks/permissions (a corrupted backup was
  reproduced; that is the failure path, not a filesystem permission test).
- Diagnostics at 10,000 retained incidents and sustained multi-module storms; only
  primitive and 100-repeat live scenarios were measured.
