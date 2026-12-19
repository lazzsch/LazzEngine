# Publishing and consuming the LazzEngine API

## Coordinates and source of truth

The public publication is `net.lazz:lazzengine-api` in
`https://maven.pkg.github.com/lazzsch/LazzEngine`. Its version is read from
`core/version.txt`; no separate API version is maintained. Current coordinates:

```text
net.lazz:lazzengine-api:2.0.0-rc.6
```

Only `:api` is published. Core and external module API artifacts are never included.
The workflow checks that a semantic version tag matches the version file, runs
`:api:test` and `:core:test`, verifies the JAR boundary and refuses an already published
version. It invokes only `:api` publication tasks; it never packages or publishes Core.
The current Core packaging flag is `production=true` (required for release artifacts; API publication still publishes `:api` only). Published Maven versions are immutable.

## Publishing

Push a new semantic version tag (for example `v2.0.0-rc.6`, then a future stable tag) to
run `.github/workflows/publish-api.yml`. No ordinary `main` commit publishes a package.
Authorized maintainers can also run **Publish public API** manually in the GitHub Actions
tab and provide an existing source tag. Manual runs publish the API source from the
selected workflow branch and require `api/src/main`, `api/src/test`, and
`core/version.txt` to match the supplied immutable tag. This supports publishing from an
existing source tag without moving it.

The workflow needs only `contents: read` and `packages: write`. It uses the repository's
short-lived `GITHUB_TOKEN` as the publisher and never stores a PAT. Ensure the repository
Actions setting allows `GITHUB_TOKEN` to write packages. The first publication may need
the package linked to this repository; keep package visibility unchanged/private unless
an owner explicitly authorizes a visibility change. The workflow verifies the version
through the GitHub Packages API and fetches the published POM and JAR before succeeding.

## Consumer credentials and access

Consumers need read access to the repository/package. GitHub Packages Maven authentication
uses a username and token even when package visibility is public. For a classic personal
access token, grant `read:packages`; private repository access may also require `repo`.
Where supported, use a fine-grained token or GitHub App installation token with access to
the repository and package read permission. Use the narrowest token supported by your
organization.

For a local Gradle user, store credentials outside the project:

```properties
# ~/.gradle/gradle.properties
gpr.user=YOUR_GITHUB_USERNAME
gpr.key=YOUR_READ_PACKAGES_TOKEN
```

On Windows the file is `%USERPROFILE%\.gradle\gradle.properties`. In CI, inject secrets
as `GITHUB_ACTOR` and `GITHUB_TOKEN` environment variables. Never commit credentials,
place them in checked-in Gradle files, or print them in logs.

## Version selection

Use a fixed version for reproducible released modules:

```kotlin
compileOnly("net.lazz:lazzengine-api:2.0.0-rc.6")
```

Use dynamic selection only for local development or automated compatibility checks:

```kotlin
dependencies {
    // Latest version published to this Maven repository, including release candidates.
    compileOnly("net.lazz:lazzengine-api:latest.integration")
}

configurations.configureEach {
    resolutionStrategy.cacheDynamicVersionsFor(0, "seconds")
}
```

Gradle caches dynamic and changing module metadata. To force a fresh lookup:

```shell
./gradlew --refresh-dependencies compileKotlin
```

`2.+` is a dynamic version and can move as new 2.x releases appear. It may also select a
release candidate according to Gradle's version ordering. `latest.integration` asks
Gradle for the latest version in the Maven repository and can select release candidates.
Both are development-only choices; do not use dynamic versions in released modules.
Pin stable and RC versions explicitly (`2.0.0`, `2.0.0-rc.6`). GitHub Packages'
`maven-metadata.xml` supplies the versions Gradle uses for dynamic selection. The
reusable build file at `docs/templates/external-module.build.gradle.kts` defaults to the
fixed RC.4 version and allows the dynamic selector with
`-PlazzengineApiVersion=latest.integration`.

## IntelliJ IDEA

1. Configure credentials in the user's Gradle properties file or environment.
2. Open the independent module project (not this engine checkout).
3. Add the GitHub Packages Maven repository and `compileOnly` dependency shown in
   [API_ARTIFACT.md](API_ARTIFACT.md).
4. In the Gradle tool window, click **Reload All Gradle Projects**. If a just-published
   version is still cached, run `./gradlew --refresh-dependencies` in the project.

## Another GitHub Actions workflow

Grant the consumer workflow read access to this repository/package in package settings.
Then use minimum permissions and pass the token only to Gradle:

```yaml
permissions:
  contents: read
  packages: read

steps:
  - uses: actions/checkout@v4
  - uses: actions/setup-java@v4
    with:
      distribution: temurin
      java-version: '21'
  - uses: gradle/actions/setup-gradle@v4
  - name: Compile module
    run: ./gradlew --no-daemon compileKotlin
    env:
      GITHUB_ACTOR: ${{ github.actor }}
      GITHUB_TOKEN: ${{ secrets.GITHUB_TOKEN }}
```

If the consumer repository is not authorized to read this package with its own
`GITHUB_TOKEN`, configure a dedicated read-only package credential as an Actions secret.
Do not grant `packages: write` to consumers.

## Verification commands

```shell
./gradlew --no-daemon :api:test :core:test
./gradlew --no-daemon :api:verifyPublicApiJar :api:sourcesJar :api:javadocJar
```

To inspect versions in GitHub, visit the repository's **Packages** page. The Maven
endpoint is `https://maven.pkg.github.com/lazzsch/LazzEngine`.
