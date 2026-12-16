# Roadmap

## Release history

| Version | Delivered |
|---|---|
| **RC2** | Public `lazzengine-api` distribution, Maven publication, typed native service contracts |
| **RC3** | SmartInventory differential in-place rendering, `SmartInventoryAdvancedApi`, sessions |
| **RC4** | Native Diagnostics, incidents, health monitoring, in-game alerts, Discord Webhooks |

RC4 is a pre-release; it is not a stable-release promise. Planned items below have no
committed dates.

## Delivered in this pass

- [x] Phase 0 audit (`docs/AUDIT_V2.md`).
- [x] Typed service registry with owner, version, generation, state, leases, dependents.
- [x] Package-level API sharing and per-module class loaders.
- [x] Explicit dependency graph with required/optional/transitive/version/cycle checks.
- [x] SAFE and ISOLATED reload planning.
- [x] Lifecycle state machine.
- [x] Per-module resource registry and listener/task helpers.
- [x] Transactional reload with backups, snapshots, rollback and verification.
- [x] Semantic version constraints and basic binary API compatibility checking.
- [x] Zip-slip and zip-bomb protection for resource extraction.
- [x] Weak/scoped reflection caches.
- [x] Admin commands and diagnostics.
- [x] Example API/implementation split and three consumers.
- [x] Independent `lazzengine-api` public artifact; native services remain in Core.
- [x] API-only sample module validated on Paper.
- [x] State policies STRICT/BEST_EFFORT with snapshot deduplication.
- [x] Automated unit tests for the V2 primitives.
- [x] Documentation set.
- [x] Isolated Paper 1.21.8 and 1.21.10 runtime validation.
- [x] CommandAPI 12.1.0 upgrade (11.2.0 failed on 1.21.10 with VerifyError).
- [x] 100 successful live hot-reload cycles with stable class loader/metaspace/thread
  counts after diagnostic GC.
- [x] 1000 successful live hot-reload cycles: 0 Paper errors, 9 stable
  `ModuleClassLoader` rows, heap 238 MB / metaspace 137 MB after GC.
- [x] Failure/rollback, optional/missing dependency, concurrent reload and quiesce
  timeout scenarios on Paper.
- [x] Rollback failure reproduced with a corrupted backup (`ROLLBACK_FAILED`, server
  responsive, affected modules marked `FAILED`).
- [x] Activity reload with force-loaded chunks, tagged entities and command
  re-registration; tracked resources released on unload.
- [x] Module-owned persistence demo (commit, idempotent merge, failed-transaction
  rollback, reload verification without replay).
- [x] Runtime validation of state policies (`BEST_EFFORT` continues, `STRICT` aborts and
  records `FAILED`).
- [x] Async scheduler thread-pool regression fix.
- [x] Shutdown config-preservation and recursive-disable propagation fixes.
- [x] Native diagnostics service, incident fingerprinting/grouping/sanitization and JSONL
  persistence with restart replay.
- [x] Health states, passive incident pressure and active off-thread health checks with
  timeouts and unload cleanup.
- [x] Public `net.lazz.api.diagnostics` contracts and module-scoped `context.diagnostics`.
- [x] Discord webhook destinations, routing, rate limits, retries, 429 handling and
  circuit breaker; local-only mode when disabled.
- [x] Automatic capture for module/service lifecycle, managed commands/tasks/events,
  SmartInventory providers and logger throwables.
- [x] Diagnostics commands, permissions, module health indicators and diagnostics menu.
- [x] RC.3 consumer compiled against the old API jar loads and runs on RC.4.

## Explicitly not delivered

- [ ] LIVE_SWAP. Deferred to avoid unsafe class identity changes.
- [ ] Automatic dependency auto-install/auto-load from Maven at runtime.
- [ ] Full CI integration test harness.
- [ ] TPS/MSPT with real players.
- [ ] Database-aware rollback and schema migrations.
- [ ] Signed modules / trust policy.
- [ ] Lazy module activation.

## Next candidates

1. Extend the integration harness with connected players and command-tree changes.
2. Optional stable API loader for LIVE_SWAP, guarded by an opt-in flag.
3. Module repository resolution with checksums and signature verification.
4. Coroutine scope integration for modules using Kotlin coroutines.
5. Structured metrics (load time, reload time, service lease wait) via an admin endpoint.
