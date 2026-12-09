import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.publish.maven.tasks.PublishToMavenRepository
import java.util.Properties
import java.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile

plugins {
    kotlin("jvm")
    `maven-publish`
    id("org.jetbrains.dokka-javadoc") version "2.3.0"
}

group = "net.lazz"

// core/version.txt is the sole version source for the engine and its public API.
val engineVersionFile = rootProject.file("core/version.txt")
val engineVersion = Properties().apply {
    engineVersionFile.inputStream().use(::load)
}.getProperty("version")?.trim()?.takeIf(String::isNotEmpty)
    ?: throw GradleException("Missing version in ${engineVersionFile.relativeTo(rootProject.projectDir)}")

version = engineVersion

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    // Paper types are part of the API signatures but supplied by the Paper server.
    compileOnly("io.papermc.paper:paper-api:1.21.10-R0.1-SNAPSHOT")
}

kotlin {
    jvmToolchain(21)
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

java {
    withSourcesJar()
    withJavadocJar()
}

val dokkaJavadoc by tasks.named("dokkaGeneratePublicationJavadoc")
tasks.named<Jar>("javadocJar") {
    dependsOn(dokkaJavadoc)
    from(layout.buildDirectory.dir("dokka/javadoc"))
}

tasks.jar {
    archiveFileName.set("lazzengine-api.jar")
    destinationDirectory.set(rootProject.layout.projectDirectory.dir("libs"))
}

val verifyPublicApiJar by tasks.registering {
    group = "verification"
    description = "Ensures the published API jar contains only public API classes."
    dependsOn(tasks.jar)
    doLast {
        val jarFile = tasks.jar.get().archiveFile.get().asFile
        val entries = ZipFile(jarFile).use { zip ->
            zip.entries().asSequence().map { it.name }.toList()
        }
        val classes = entries.filter { it.endsWith(".class") }
        check(classes.isNotEmpty()) { "The public API jar contains no class files: $jarFile" }
        val invalid = classes.filterNot { it.startsWith("net/lazz/api/") }
        check(invalid.isEmpty()) { "Non-API classes found in public jar: ${invalid.joinToString()}" }
        check(classes.none { it.startsWith("net/lazz/core/") }) {
            "Core implementation classes must never be published in lazzengine-api."
        }
    }
}

val verifyVersionNotPublished by tasks.registering {
    group = "verification"
    description = "Fails if this immutable API version is already present in GitHub Packages."
    doLast {
        val username = providers.gradleProperty("gpr.user")
            .orElse(providers.environmentVariable("GITHUB_ACTOR")).orNull
        val token = providers.gradleProperty("gpr.key")
            .orElse(providers.environmentVariable("GITHUB_TOKEN")).orNull
        if (username.isNullOrBlank() || token.isNullOrBlank()) {
            throw GradleException("GitHub Packages credentials are required (gpr.user/gpr.key or GITHUB_ACTOR/GITHUB_TOKEN).")
        }
        val pom = "https://maven.pkg.github.com/lazzsch/LazzEngine/net/lazz/lazzengine-api/$engineVersion/lazzengine-api-$engineVersion.pom"
        val connection = URL(pom).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        val auth = Base64.getEncoder().encodeToString("$username:$token".toByteArray())
        connection.setRequestProperty("Authorization", "Basic $auth")
        connection.setRequestProperty("Accept", "application/xml")
        try {
            when (connection.responseCode) {
                404 -> Unit
                200 -> throw GradleException("Refusing to overwrite existing Maven version net.lazz:lazzengine-api:$engineVersion")
                else -> throw GradleException("Cannot safely check existing package version; GitHub Packages returned HTTP ${connection.responseCode}.")
            }
        } finally {
            connection.disconnect()
        }
    }
}

publishing {
    publications {
        create<MavenPublication>("lazzengineApi") {
            groupId = "net.lazz"
            artifactId = "lazzengine-api"
            version = engineVersion
            from(components["java"])
        }
    }
    repositories {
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
}

tasks.withType<PublishToMavenRepository>().configureEach {
    dependsOn(verifyPublicApiJar, verifyVersionNotPublished)
}
