plugins {
    kotlin("jvm")
    `maven-publish`
}

group = "net.lazz"
version = "2.0.0-rc.2"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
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

tasks.jar {
    archiveFileName.set("lazzengine-api.jar")
    destinationDirectory.set(rootProject.layout.projectDirectory.dir("libs"))
}

publishing {
    publications {
        create<MavenPublication>("lazzengineApi") {
            groupId = "net.lazz"
            artifactId = "lazzengine-api"
            version = project.version.toString()
            from(components["java"])
        }
    }
}
