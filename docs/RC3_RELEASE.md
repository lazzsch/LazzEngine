# LazzEngine 2.0.0-rc.3 release notes

LazzEngine 2.0.0-rc.3 is a GitHub prerelease intended for integration testing and
external-module development. It is **not** a stable release and is not approved for
production deployment.

## Build gate and release status

`core/version.txt` uses `production=true` to enable the repository's guarded official
Core packaging tasks (`build`, `jar`, and `shadowJar`). This flag is a build eligibility
gate; it does not mark a semantic version as stable. The `-rc.3` version and GitHub's
prerelease flag remain the release status. The guard in the root Gradle build remains
enabled and rejects Core packaging when the flag is false.

The ShadowJar task now sets its output directory explicitly to `core/build/libs`. With
Gradle 9.4.1 and Shadow 9.4.1, leaving the output parent unset caused Gradle to fail in
`PreCreateOutputParentsStep` before any task action or production guard ran.

## Build and verify locally

```powershell
.\gradlew.bat --no-daemon :api:test :core:test
.\gradlew.bat --no-daemon :api:verifyPublicApiJar :api:sourcesJar :api:javadocJar :core:shadowJar
```

The Core plugin JAR is `core/build/libs/LazzEngine-2.0.0-rc.3.jar`. The API publication coordinates are
`net.lazz:lazzengine-api:2.0.0-rc.3`; its binary, sources, Javadoc, POM and Gradle module
metadata are published by the existing tag-triggered workflow.

## Included release material

- `CHANGELOG.md`
- `docs/SMART_INVENTORY.md`
- `docs/SMART_INVENTORY_MIGRATION.md`
- Core executable plugin JAR and public API JAR as GitHub release assets

Consumers should use a fixed RC version while validating. Do not resolve a dynamic
version in a released module. The public API is `compileOnly`; the Core remains installed
on the Paper server.
