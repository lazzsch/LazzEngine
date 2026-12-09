plugins {
    kotlin("jvm") version "2.3.20"
}

group = "net.lazz.modules"
version = "1.0.0"

val githubPackagesUser = providers.gradleProperty("gpr.user")
    .orElse(providers.environmentVariable("GITHUB_ACTOR"))
    .orElse("lazzsch")
val githubPackagesToken = providers.gradleProperty("gpr.key")
    .orElse(providers.environmentVariable("GITHUB_TOKEN"))

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven {
        name = "GitHubPackages"
        url = uri("https://maven.pkg.github.com/lazzsch/LazzEngine")
        credentials {
            username = githubPackagesUser.get()
            password = githubPackagesToken.orNull.orEmpty()
        }
    }
}

val lazzEngineApiVersion = providers.gradleProperty("lazzengineApiVersion")
    .orElse("2.0.0-rc.3")

dependencies {
    // Override with -PlazzengineApiVersion=latest.integration during development.
    compileOnly("net.lazz:lazzengine-api:${lazzEngineApiVersion.get()}")
    compileOnly("io.papermc.paper:paper-api:1.21.10-R0.1-SNAPSHOT")
    implementation(kotlin("stdlib"))
}

configurations.configureEach {
    resolutionStrategy.cacheDynamicVersionsFor(0, "seconds")
}

kotlin {
    jvmToolchain(21)
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}
