# Build and Release

LazzEngine uses the Gradle Wrapper, Kotlin 2.3.20 and Java 21. The Core and public API
versions are sourced from `core/version.txt`; the API module never has a separate version.

The root Gradle build includes only `:core` and `:api`. External modules are developed as
independent Gradle projects; the root `modules/` directory is retained as legacy source
snapshots and is not included or built here. `examples/` and `integration/` are also
independent builds for demonstrations and compatibility fixtures.

## Version and production guard

`core/version.txt` contains:

```properties
version=2.0.0-rc.6
production=true
```

- `production=true` is required for official Core packaging (`:core:build`,
  `:core:shadowJar`). Changing it changes the release guard and must be done only by the
  release process.
- `production` is a **build packaging guard**, separate from `environment: PRODUCTION` in
  `diagnostics.yml` and separate from whether a release candidate is declared stable.
- RC4 remains a pre-release even with `production=true`.
- Published Maven versions are immutable; remove/republish is refused by the workflow.

## Local commands

Use `./gradlew` on Linux/macOS or `.\gradlew.bat` on Windows.

```powershell
# Compile and run unit tests
.\gradlew.bat :api:clean :api:test :core:test

# Public API verification and documentation artifacts
.\gradlew.bat :api:verifyPublicApiJar :api:jar :api:sourcesJar :api:javadocJar

# Official Core shadow JAR (production=true)
.\gradlew.bat :core:build

# Legacy compile artifact for old modules
.\gradlew.bat :core:coreLibJar

# Non-production integration test jar (isolated Paper harness only)
.\gradlew.bat :core:integrationTestJar
```

Key outputs:

```text
core/build/libs/LazzEngine-2.0.0-rc.6.jar
libs/lazzengine-api.jar
api/build/libs/api-2.0.0-rc.6-sources.jar
api/build/libs/api-2.0.0-rc.6-javadoc.jar
libs/core-lib.jar       # legacy
```

API Javadoc is generated with Dokka (`org.jetbrains.dokka-javadoc`).

`coreLibJar` remains an explicit compatibility artifact for older examples and integration
fixtures that compile against Core implementation classes. It is not part of normal builds.
The local deployment task is opt-in, has no machine-specific default, and is not attached
to `shadowJar` or `build`:

```powershell
.\gradlew.bat :core:deployLocalCoreJar -PlocalServerPluginsDir="C:\path\to\server\plugins"
# Alternatively set LAZZENGINE_TEST_PLUGINS_DIR.
```

## Test suites

Standard suite:

```powershell
.\gradlew.bat :core:test
```

RC4 reported 114 registered tests, 110 executed, 4 opt-in skipped, 0 failures. Skipped
tests are opt-in stress/GC/load tests; they are not coverage percentages.

Opt-in suites:

```powershell
.\gradlew.bat :core:test "-Dlazz.stress=true" "-Dlazz.gc.test=true" --tests "*ModuleClassLoaderCycleTest"
.\gradlew.bat :core:test "-Dlazz.load.test=true" --tests "*DiagnosticsServiceLoadTest"
```

Tests run on JVM; the isolated Paper harness under `integration/` validates Paper 1.21.8
and 1.21.10 runtime behavior (see [integration/README.md](../integration/README.md) and
[Test Report](TEST_REPORT.md)).

## API boundary verification

`:api:verifyPublicApiJar` fails if:

- the API jar has no classes;
- any class is outside `net/lazz/api/`;
- any `net/lazz/core/` class is present.

The release workflow repeats these checks on the staged artifacts.

## GitHub Actions workflows

### `.github/workflows/release-engine.yml`

Triggered by a semantic release-candidate tag `v*`:

1. validates tag regex `vMAJOR.MINOR.PATCH-rc.N`, version match and `production=true`;
2. runs `:api:test :core:test`;
3. builds `:api:verifyPublicApiJar :api:sourcesJar :api:javadocJar :core:shadowJar`;
4. stages Core, API binary/sources/Javadoc and current API/service documentation, extracting
   matching release notes from `CHANGELOG.md`;
5. verifies `plugin.yml`, API boundary and computes `SHA256SUMS.txt`;
6. creates a **prerelease** (`draft: false`) with the generated release body including the
   SHA-256 table.

It does not publish a stable release.

### `.github/workflows/publish-api.yml`

Triggered by `v*` tags (and manual `workflow_dispatch` with an existing source tag):

1. validates tag/version parity and whether the tag is a push or manual source;
2. runs `:api:test :core:test`;
3. cleans and rebuilds `:api:verifyPublicApiJar :api:jar :api:sourcesJar :api:javadocJar`;
4. refuses to overwrite an existing Maven version;
5. publishes `net.lazz:lazzengine-api` to GitHub Packages;
6. downloads and compares published POM/JAR/sources/Javadoc/module metadata and SHA-256;
7. compiles an independent Gradle consumer using the remote coordinate (no `mavenLocal`,
   local JAR or `includeBuild`).

RC4 release run: https://github.com/lazzsch/LazzEngine/actions/runs/48648042861

RC4 API publish run: https://github.com/lazzsch/LazzEngine/actions/runs/48648042786

Both completed successfully. The first release attempt failed on a transient Maven Central
HTTP 429 while resolving Dokka's BOM; a rerun succeeded without code changes.

## Publishing a release (maintainers)

1. Confirm tests and API verification.
2. Ensure `core/version.txt` contains the intended version and `production=true`.
3. Commit and push the release commit on the official branch.
4. Create and push an annotated tag:

```powershell
git tag -a v2.0.0-rc.6 -m "LazzEngine 2.0.0-rc.6"
git push origin v2.0.0-rc.6
```

5. Wait for both workflows to succeed.
6. Verify the release assets, `SHA256SUMS.txt`, and independent remote consumer step.
7. Do not overwrite existing RC tags or Maven versions.

Never place PATs/tokens in workflow files or commits. The publish workflow uses the
repository `GITHUB_TOKEN` with `contents: read` / `packages: write`.

## Consumer verification

External consumers resolve:

```kotlin
compileOnly("net.lazz:lazzengine-api:2.0.0-rc.6")
```

via `https://maven.pkg.github.com/lazzsch/LazzEngine` with credentials having
`read:packages`. See [API Artifact](API_ARTIFACT.md) and
[API Publishing](API_PUBLISHING.md).

For reproducibility, pin fixed RC versions in released modules. Dynamic versions such as
`latest.integration` are development-only.

## Local release checks

Before publishing:

```powershell
git diff --check
.\gradlew.bat :api:clean :api:test :api:verifyPublicApiJar :api:sourcesJar :api:javadocJar
.\gradlew.bat :core:test :core:build
```

Also verify the local server installation with the final jar and check that no old Core
jar remains in `plugins/`. Back up the previous Core and data folder outside `plugins/`.
