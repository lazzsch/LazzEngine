# LazzEngine V2 - Release Candidate

Status: **release candidate, not production-approved**. This document records the
evidence collected for `2.0.0-rc.1`. It does not authorize publishing artifacts, pushing
branches, enabling `production=true`, or deploying to a live server.

- Version: `2.0.0-rc.1`
- Branch: `feature/lazzengine-v2`
- `core/version.txt`: `production=false` (unchanged)
- Target: Paper 1.21.10 (`api-version: 1.21`), also booted on Paper 1.21.8
- Folia: out of scope

## Artifacts

| Artifact | Purpose | How to build |
|---|---|---|
| `LazzEngine.jar` | Engine plugin (non-production integration build) | `.\gradlew.bat :core:integrationTestJar` |
| `libs/lazzengine-api.jar` | Public API for new external modules | `.\gradlew.bat :api:jar` |
| `libs/core-lib.jar` | Legacy compile artifact for old modules | `.\gradlew.bat :core:coreLibJar` |

`lazzengine-api` contains only `net.lazz.api.*` (0 `net.lazz.core.*` entries) and has no
dependency on the Core. Native services (database, file, geo, language, log, module,
restart, smartinventory, task, user) remain in the Core and keep their lifecycle.

## Evidence

### Build and unit tests

- `:core:compileKotlin`: PASS.
- `:core:test`: 58 tests, 56 executed, 2 opt-in skipped, 0 failures.
- `:core:coreLibJar`: PASS.
- `:api:jar`: PASS, no Core classes.
- `examples/build`: PASS.
- `integration/build`: PASS.
- `:core:integrationTestJar`: PASS (explicit non-production artifact).
- `:core:build` / `shadowJar`: blocked by `production=false` as intended.

### Paper runtime (isolated, no players)

- Boot on 1.21.8 and 1.21.10: modules loaded, typed API identity verified.
- API-only sample: native services injected, command registered, state restored,
  hot reload succeeded.
- Hot reload v1 -> v2: dependents reloaded, independent modules unchanged, state
  restored.
- Failure suite: corrupted jar, binary-incompatible API, onLoad/onEnable failure,
  onDisable failure, missing/optional dependency, quiesce timeout, concurrent reload.
- State policy: `BEST_EFFORT` export failure continues; `STRICT` export failure aborts
  before unload and is recorded as `FAILED`; `STRICT` restore failure rolls back to the
  previous jar (`ROLLED_BACK`) and restores state once; recovery reload succeeds.
- Activity: force-loaded chunks + tagged entities; unload released the tracked resource,
  command re-registered, activity recreated.
- Persistence: module-owned H2 commit/idempotent merge/failed-transaction rollback;
  reload verified the database without replaying transactions.
- Rollback failure: corrupted backup produced `ROLLBACK_FAILED`; the server stayed
  responsive and affected modules were marked `FAILED`.
- 100/100 and 1000/1000 live reloads: 0 Paper ERROR lines in the 1000-cycle run,
  stable heap/metaspace/classloader/thread counts after diagnostic GC.
- Final `2.0.0-rc.1` rerun with 11 modules: 100/100 reloads, average 2851 ms, max
  3014 ms, heap 227 MB / metaspace 141 MB after GC, 11 `ModuleClassLoader` rows, 0 real
  ERROR lines.
- Paper 1.21.8 also booted and hot-reloaded v1 -> v2 with the same 11 modules.

Detailed logs and numbers: `docs/TEST_REPORT.md` and `docs/BENCHMARKS.md`.

## Known limitations

- No real players, production worlds, or production plugin stack were used.
- No Folia support.
- Reload cost is dominated by two CommandAPI/Paper datapack reloads (~2.9 s for a
  7-module graph in this environment); it is not a general performance guarantee.
- Rollback failure was reproduced with a corrupted backup, not with an OS-locked or
  immutable file.
- No database schema migration/rollback contract; the persistence demo covers
  module-owned transactions only.
- Command-tree changes with connected clients were not tested.
- No automatic dependency download, signatures, or trust policy.

## Release checklist

- [x] Public API artifact separated from Core implementations.
- [x] Native services kept in Core with their lifecycle intact.
- [x] External modules can compile against `lazzengine-api` only.
- [x] Unit tests and isolated Paper scenarios pass.
- [x] Failure, rollback, activity, persistence and state-policy evidence recorded.
- [x] Version bumped to `2.0.0-rc.1`.
- [ ] Production approval (requires real-player/production evidence).
- [ ] Publish artifacts.
- [ ] Push branch / merge.

The unchecked items are intentionally **not** performed by this RC.
