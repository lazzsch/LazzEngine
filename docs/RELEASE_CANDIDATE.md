# LazzEngine V2 - Release Candidate

Status: **pre-release / release candidate**. This page indexes the RC4 release-candidate
record. It is superseded by the published release notes in
[RC4_RELEASE.md](RC4_RELEASE.md), with detailed evidence in [TEST_REPORT.md](TEST_REPORT.md)
and [BENCHMARKS.md](BENCHMARKS.md).

- Version: `2.0.0-rc.4`
- Branch: `feature/lazzengine-v2`
- Commit: `e58e9384f592305ca1319a7b308426aab5a737b5`
- Tag: `v2.0.0-rc.4`
- `core/version.txt`: `production=true` (official packaging guard)
- Release:
  https://github.com/lazzsch/LazzEngine/releases/tag/v2.0.0-rc.4
- GitHub Packages:
  https://github.com/lazzsch/LazzEngine/packages
- Maven:
  `net.lazz:lazzengine-api:2.0.0-rc.4` at
  https://maven.pkg.github.com/lazzsch/LazzEngine

RC4 is **not** declared stable. Folia remains out of scope.

## Artifacts

| Artifact | Purpose |
|---|---|
| `LazzEngine-2.0.0-rc.4.jar` | Executable Core plugin (published release asset) |
| `lazzengine-api-2.0.0-rc.4.jar` | Public API binary (release asset + GitHub Packages) |
| `lazzengine-api-2.0.0-rc.4-sources.jar` | API sources |
| `lazzengine-api-2.0.0-rc.4-javadoc.jar` | API Javadoc |
| `libs/core-lib.jar` | Legacy compile artifact; not for new modules |

The public API jar contains only `net.lazz.api.*` and zero `net.lazz.core.*` entries.
Native services remain inside the Core.

## Evidence summary

- `:core:test`: 114 registered, 110 executed, 4 opt-in skipped, 0 failures.
- Opt-in load suite executed separately (10k incidents, 100k repeats, concurrent reports,
  JSONL replay/retention).
- `:api:verifyPublicApiJar`, `:api:sourcesJar`, `:api:javadocJar`: PASS.
- `:core:build` / `shadowJar`: PASS with official packaging guard.
- Isolated Paper 1.21.8 and 1.21.10 scenarios, Discord HTTP mock, local Purpur 1.21.10
  homologation, and RC3 consumer compatibility: PASS.
- GitHub release and API publication workflows: success; remote independent consumer
  compiled against the published Maven coordinate.

## Known limitations

- No real-player/production-world load validation.
- Graphical menu interactions and VoxyHolograms hotbar editor remain manual checks.
- Automatic diagnostics capture is limited to LazzEngine-managed boundaries.
- Sanitization is best-effort; queued writes may be lost on abrupt JVM crash.
- Folia and non-Paper platforms are not supported.
