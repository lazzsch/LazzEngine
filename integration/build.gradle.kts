import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    kotlin("jvm") version "2.3.20" apply false
}

val paperVersion = "1.21.10-R0.1-SNAPSHOT"
val coreLib = rootProject.file("../libs/core-lib.jar")
val exampleApi = rootProject.file("../examples/lazz-pvp-api/build/libs/lazz-pvp-api.jar")

subprojects {
    apply(plugin = "org.jetbrains.kotlin.jvm")

    group = "net.lazz.integration"
    version = "1.0.0"

    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
    }

    extensions.configure<KotlinJvmProjectExtension> {
        jvmToolchain(21)
    }

    tasks.withType<KotlinCompile>().configureEach {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        }
    }

    dependencies {
        if (project.name != "rc3") {
            add("compileOnly", files(coreLib))
        }
        add("compileOnly", "io.papermc.paper:paper-api:$paperVersion")
        if (project.name != "pvp-bad-api" && project.name != "rc3") {
            add("compileOnly", files(exampleApi))
        }
        if (project.name == "rc3") {
            add("compileOnly", files(rootProject.file("../.integration/artifacts/lazzengine-api-rc3.jar")))
        }
    }

    tasks.withType<ProcessResources>().configureEach {
        filesMatching("module-*.yml") {
            expand("projectVersion" to project.version.toString())
        }
    }

    tasks.withType<Jar>().configureEach {
        archiveFileName.set("${project.name}.jar")
    }
}
