# LazzEngine public API artifact

New external modules compile against the standalone API contract. The implementation
and native services stay in the Core and are provided by the Paper server at runtime.

```text
net.lazz:lazzengine-api:2.0.0-rc.7
Repository: https://maven.pkg.github.com/lazzsch/LazzEngine
Release:    https://github.com/lazzsch/LazzEngine/releases/tag/v2.0.0-rc.7
```

RC7 coordinates are prepared for GitHub Packages publication. The remote publication has
not been run. A successful publication contains the API binary, sources, Javadoc archive, POM,
Maven metadata and Gradle module metadata. It is built from `:api`; `core-lib.jar`,
`net.lazz.core.*`, and APIs owned by external modules are not included. Paper API is a
`compileOnly` dependency, so consumers should also declare Paper as `compileOnly` for
Paper types.

The checksum is generated from the clean RC6 build and recorded in the release assets; the
older RC5 checksum does not describe this version.

## Gradle Kotlin DSL consumer

GitHub Packages Maven repositories require authentication even for packages that might
later be made public. For private packages, each consumer must have read access to the
package/repository. A fine-grained token or GitHub App token with repository contents
read/package read access can be used where supported. A classic PAT needs `read:packages`
and access to the private repository (usually `repo`). Do not put credentials in the
build file or commit them.

Put credentials in the user's Gradle properties file (`~/.gradle/gradle.properties`,
`%USERPROFILE%\.gradle\gradle.properties` on Windows):

```properties
gpr.user=YOUR_GITHUB_USERNAME
gpr.key=YOUR_READ_PACKAGES_TOKEN
```

Alternatively set `GITHUB_ACTOR` and `GITHUB_TOKEN` in the process environment. The
token must have package read access. Do not define either credential in a tracked project
file or print it in build logs.

```kotlin
repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven {
        name = "GitHubPackages"
        url = uri("https://maven.pkg.github.com/lazzsch/LazzEngine")
        credentials {
            username = providers.gradleProperty("gpr.user")
                .orElse(providers.environmentVariable("GITHUB_ACTOR"))
                .orNull
            password = providers.gradleProperty("gpr.key")
                .orElse(providers.environmentVariable("GITHUB_TOKEN"))
                .orNull
        }
    }
}

dependencies {
    compileOnly("net.lazz:lazzengine-api:2.0.0-rc.7")
    compileOnly("io.papermc.paper:paper-api:1.21.10-R0.1-SNAPSHOT")
    implementation(kotlin("stdlib"))
}
```

The API is `compileOnly`: the Paper server's LazzEngine plugin supplies these classes.
Do not shade or bundle this dependency in a module jar.

See [API_PUBLISHING.md](API_PUBLISHING.md) for latest-version selectors, caches, IntelliJ
IDEA, and consumer workflows.

## API boundary

The API contains public contracts in `net.lazz.api.*`. The native Database, File, Geo,
Language, Log, Module, Restart, SmartInventory, Task, and User implementations remain in
the Core. The publication task validates that every class in the API JAR is under
`net/lazz/api/` and rejects any Core implementation class. The API does not include
X1, NPC, Hologram, PvP, or other module-specific APIs.

The Core owns native service construction and shutdown. A module may release resources it
creates and registers, but must not close or retain a native service beyond the API's
documented lease/lifecycle contracts. See [module development](MODULE_DEVELOPMENT.md).

## Diagnostics and health

RC.4 adds `net.lazz.api.diagnostics`:

- `DiagnosticsApi`
- `DiagnosticSeverity`, `DiagnosticStatus`, `DiagnosticSourceType`
- `HealthStatus`, `HealthCheck`, `HealthCheckResult`
- `DiagnosticSnapshot`, `HealthSnapshot`, `DiagnosticStatistics`, `DiagnosticEvent`

Modules reach the module-scoped instance through `context.diagnostics`; no Core class is
needed. See [DIAGNOSTICS_API.md](DIAGNOSTICS_API.md). The API remains additive: an RC.3
consumer compiled against `lazzengine-api:2.0.0-rc.3` loads on RC.4 without recompilation.

## Module menu buttons

RC.5 adds `net.lazz.api.module.ModuleMenuButton` and
`ModuleContext.registerMenuButton(button)`. A module can register a custom button for
its own page in `/lm`; clicks can open the module's own menu (for example `/vh`). The
button is rendered on the server thread with the module's public `ModuleContext` and is
removed automatically on disable/unload. Legacy `core-lib.jar` registrations remain
supported. See [MODULE_DEVELOPMENT.md](MODULE_DEVELOPMENT.md#42-module-detail-menu-buttons).

## Local checks

```powershell
.\gradlew.bat :api:clean :api:test :api:verifyPublicApiJar :api:sourcesJar :api:javadocJar
```

For local development without remote publication, `:api:publishToMavenLocal` is
available. External release validation must use GitHub Packages instead of `mavenLocal()`.
