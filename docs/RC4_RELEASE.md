# LazzEngine 2.0.0-rc.4

**Pre-release — not a stable release.**

RC4 adds the native Lazz Diagnostics service, public diagnostics/health API, in-game and
Discord administrative alerts, grouped incidents, health monitoring, local persistence and
administrative menus.

## Highlights

- Native `DiagnosticsService` with sanitized incident capture, fingerprint grouping,
  occurrence counting and JSONL persistence.
- Public `net.lazz.api.diagnostics` contracts; module-scoped `context.diagnostics`.
- Automatic capture for module/service lifecycle, managed commands/tasks/events,
  SmartInventory providers and logger throwables.
- Health states, passive incident pressure and active off-thread health checks.
- In-game chat/action-bar/sound alerts, login summaries and clickable incident links.
- Discord webhook destinations, routing, rate limits, retries, circuit breaker and
  optional original-message updates.
- Main-menu diagnostics indicator with severity counts, engine state, server identity and
  latest incident.
- Diagnostics centre, settings menu, export and administrative incident actions.
- Server identity (id/name/network/environment/region/instance) in incidents, exports,
  menus and Discord.
- Additive API; RC.3-compiled consumers continue to load without recompilation.

## Compatibility

Validated on Paper 1.21.8 and 1.21.10, plus the local Purpur 1.21.10 server.
VoxyHolograms 0.2.0 (compiled against RC.3) loaded without recompilation and restored its
holograms. RC.2 and RC.3 releases/tags are not modified.

## Verification

- `:api:test`, `:core:test` (114 registered; 110 executed; 4 opt-in skipped; 0 failures)
- opt-in load suite executed separately
- `:api:verifyPublicApiJar`, sources and Javadoc
- official guarded Core shadow JAR
- isolated Paper integration scenarios
- Discord local HTTP mock (no real webhook)
- SHA-256 file included below and in `SHA256SUMS.txt`

## Known limitations

- Diagnostics menus were not validated with a connected graphical client.
- In-game alerts were not exercised with a real player on the local server.
- Automatic capture does not cover work outside LazzEngine-managed boundaries; modules
  must report those failures manually.
- Sanitization is best-effort and cannot prove arbitrary text contains no secret.
- Writes still queued during an abrupt crash can be lost; partially written JSONL lines
  are skipped on replay.
- Folia remains out of scope.

See `DIAGNOSTICS.md`, `DIAGNOSTICS_API.md`, `HEALTH_MONITORING.md`,
`DISCORD_INTEGRATION.md`, `MODULE_DEVELOPMENT.md` and `API_ARTIFACT.md`.
