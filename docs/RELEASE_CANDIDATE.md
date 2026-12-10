# LazzEngine V2 - Release Candidate

Status: **release candidate, not production-approved**. This document records the
evidence collected for `2.0.0-rc.4`. It does not authorize publishing artifacts, pushing
branches, enabling `production=true`, or deploying to a live server.

- Version: `2.0.0-rc.4`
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
- `:core:test`: 114 tests, 110 executed, 4 opt-in skipped, 0 failures.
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
- Final `2.0.0-rc.4` rerun with 11 modules: 100/100 reloads, average 2851 ms, max
  3014 ms, heap 227 MB / metaspace 141 MB after GC, 11 `ModuleClassLoader` rows, 0 real
  ERROR lines.
- Paper 1.21.8 booted with the official RC.4 jar (12 modules, including the
  RC.3-compiled consumer); hot reload was revalidated on 1.21.10.
- Diagnostics: 100-repeat burst grouped into one incident; command and module task
  failures attributed to `lazzapisample`; JSONL incidents survived restart; admin actions
  and sanitized export verified.
- Discord mock: first error sent one request, duplicate recurrence sent none, manual test
  sent one; local-only mode works with Discord disabled.
- Discord updates: 2 posts (incident + test) and 2 PATCH updates; duplicate recurrence did
  not create extra posts.
- Load suite: 10k incidents, 100k repeated occurrences, 16k concurrent reports, 10k JSONL
  write/replay, queue saturation; metrics in `docs/BENCHMARKS.md`.
- Main-menu indicator, in-game alert settings, diagnostics settings menu and server
  identity display are implemented; graphical validation remains a manual homologation
  step.
- Local Purpur 1.21.10 server updated to RC4: RC3 removed, existing config/data/modules
  preserved, VoxyHolograms 0.2.0 loaded and restored 2 holograms without recompilation;
  diagnostics commands responded. Backup:
  `backups/LazzEngine-rc3-20261210-203723`.
- RC.3-compiled consumer loaded and ran on RC.4 without recompilation.
- `:core:build` produced the official `LazzEngine-2.0.0-rc.4.jar`; `:api:verifyPublicApiJar`
  passed (no Core classes).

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
- Diagnostics menus were not validated with a graphical client; runtime scenarios were
  headless console/API tests.
- Diagnostics scale beyond the 100-repeat live burst and the 10k primitive benchmark was
  not measured.
- No automatic external Minecraft log interception (`external-logs` remains false).
- No automatic dependency download, signatures, or trust policy.

## Release checklist

- [x] Public API artifact separated from Core implementations.
- [x] Native services kept in Core with their lifecycle intact.
- [x] External modules can compile against `lazzengine-api` only.
- [x] Unit tests and isolated Paper scenarios pass.
- [x] Failure, rollback, activity, persistence and state-policy evidence recorded.
- [x] Version bumped to `2.0.0-rc.4`.
- [ ] Production approval (requires real-player/production evidence).
- [ ] Publish artifacts.
- [ ] Push branch / merge.

The unchecked items are intentionally **not** performed by this RC.
