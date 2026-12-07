import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    kotlin("jvm") version "2.3.20" apply false
}

val paperVersion = "1.21.10-R0.1-SNAPSHOT"
val coreLib = rootProject.file("../libs/core-lib.jar")

subprojects {
    apply(plugin = "org.jetbrains.kotlin.jvm")

    group = "net.lazz.examples"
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
        if (project.name == "lazz-api-sample") {
            add("compileOnly", files(rootProject.file("../libs/lazzengine-api.jar")))
        } else {
            add("compileOnly", files(coreLib))
        }

        if (project.name != "lazz-pvp-api") {
            add("compileOnly", "io.papermc.paper:paper-api:$paperVersion")
        }

        if (project.name != "lazz-pvp-api" && project.name != "lazz-api-sample") {
            add("compileOnly", project(":lazz-pvp-api"))
        }

        add("testImplementation", kotlin("test-junit5"))
        add("testImplementation", "org.junit.jupiter:junit-jupiter:5.11.4")
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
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
