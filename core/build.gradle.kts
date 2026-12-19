import org.gradle.api.file.DuplicatesStrategy
import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

plugins {
    id("com.gradleup.shadow") version "9.4.1"
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.codemc.org/repository/maven-public/")
    maven("https://repo.codemc.io/repository/maven-releases/")
}

dependencies {
    implementation(project(":api"))
    implementation("com.github.siom79.japicmp:japicmp:0.26.5")
    implementation("dev.jorel:commandapi-paper-shade:12.1.0")
    compileOnly("com.github.retrooper:packetevents-spigot:2.11.2") {
        exclude(group = "org.bukkit", module = "bukkit")
        exclude(group = "org.spigotmc", module = "spigot-api")
    }

    testImplementation(kotlin("test-junit5"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testImplementation("org.mockito:mockito-core:5.14.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
    }
    listOf("lazz.stress", "lazz.gc.test", "lazz.load.test").forEach { property ->
        System.getProperty(property)?.let { systemProperty(property, it) }
    }
}

tasks.jar {
    enabled = false
}

tasks.shadowJar {

    archiveClassifier.set("")
    // Shadow 9.4.1 with Gradle 9.4.1 can leave the archive output's parent unset
    // unless the destination is explicit. Gradle then fails in PreCreateOutputParentsStep
    // before task actions (including the production guard) can run.
    destinationDirectory.set(layout.buildDirectory.dir("libs"))

    mergeServiceFiles()

    duplicatesStrategy = DuplicatesStrategy.EXCLUDE

    relocate("dev.jorel.commandapi", "net.lazz.shaded.commandapi")
    relocate("com.mongodb", "net.lazz.shaded.mongodb")
    relocate("com.maxmind", "net.lazz.shaded.maxmind")
    relocate("com.fasterxml.jackson", "net.lazz.shaded.jackson")
    relocate("japicmp", "net.lazz.shaded.japicmp")
    relocate("javassist", "net.lazz.shaded.javassist")

    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
}

/**
 * Explicitly non-production artifact for the isolated Paper integration environment.
 * It does not relax the production=false guard on build/jar/shadowJar; it is never
 * written to the plugin distribution directory and is named for tests only.
 */
val integrationTestJar by tasks.registering(ShadowJar::class) {
    group = "verification"
    description = "Non-production LazzEngine jar for isolated Paper integration tests"

    archiveFileName.set("LazzEngine-integration.jar")
    destinationDirectory.set(layout.buildDirectory.dir("integration-test"))

    from(sourceSets.main.get().output)
    configurations.set(setOf(project.configurations.getByName("runtimeClasspath")))

    mergeServiceFiles()
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE

    relocate("dev.jorel.commandapi", "net.lazz.shaded.commandapi")
    relocate("com.mongodb", "net.lazz.shaded.mongodb")
    relocate("com.maxmind", "net.lazz.shaded.maxmind")
    relocate("com.fasterxml.jackson", "net.lazz.shaded.jackson")
    relocate("japicmp", "net.lazz.shaded.japicmp")
    relocate("javassist", "net.lazz.shaded.javassist")

    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")

    dependsOn(tasks.named("classes"))
}

tasks.build {
    dependsOn(tasks.shadowJar)
}

/**
 * Copies the most recent official Core JAR to the local test server's plugins folder.
 * Override the destination with -PlocalServerPluginsDir=<path> if needed.
 */
val localServerPluginsDir = providers.gradleProperty("localServerPluginsDir")
    .orElse("C:/Users/Lazz/Desktop/Principal/DevMine/voxymc/Minecraft_Testes/plugins")

val deployLocalCoreJar by tasks.registering {
    group = "deployment"
    description = "Copies the latest built Core JAR to the local server plugins folder"
    dependsOn(tasks.shadowJar)
    outputs.upToDateWhen { false }

    doLast {
        val source = tasks.shadowJar.get().archiveFile.get().asFile
        check(source.isFile) { "Core JAR was not built: ${source.absolutePath}" }

        val pluginsDir = file(localServerPluginsDir.get())
        if (!pluginsDir.exists() && !pluginsDir.mkdirs()) {
            error("Could not create local server plugins directory: ${pluginsDir.absolutePath}")
        }

        val target = File(pluginsDir, source.name)
        val outdated = pluginsDir.listFiles { file ->
            file.isFile &&
                file.name.startsWith("LazzEngine-") &&
                file.name.endsWith(".jar") &&
                file.name != source.name
        }.orEmpty()

        val blocked = outdated.filter { !it.delete() }
        if (blocked.isNotEmpty()) {
            logger.warn(
                "Deployment skipped: could not remove old LazzEngine JAR(s) in use: " +
                    blocked.joinToString { it.name }
            )
            return@doLast
        }
        outdated.forEach { logger.lifecycle("Removed old LazzEngine JAR: ${it.name}") }

        val temporary = File(pluginsDir, "${source.name}.tmp")
        try {
            source.copyTo(temporary, overwrite = true)
            Files.move(
                temporary.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (failure: FileSystemException) {
            temporary.delete()
            logger.warn(
                "Deployment skipped: ${target.name} is in use. " +
                    "Stop the local server and run :core:deployLocalCoreJar to copy it. ${failure.message}"
            )
            return@doLast
        }

        logger.lifecycle("Deployed ${source.name} to ${target.absolutePath}")
    }
}

tasks.shadowJar {
    finalizedBy(deployLocalCoreJar)
}
