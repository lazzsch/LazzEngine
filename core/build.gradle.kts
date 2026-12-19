import org.gradle.api.file.DuplicatesStrategy
import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import org.gradle.api.tasks.bundling.Jar
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import java.util.Properties
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

plugins {
    kotlin("jvm")
    id("io.papermc.paperweight.userdev")
    id("com.gradleup.shadow") version "9.4.1"
}

val versionProperties = Properties().apply {
    rootProject.file("core/version.txt").inputStream().use(::load)
}
version = versionProperties.getProperty("version")?.trim()?.takeIf(String::isNotEmpty)
    ?: throw GradleException("Missing version in core/version.txt")

val productionBuild = versionProperties.getProperty("production")?.trim()?.toBooleanStrictOrNull()
    ?: throw GradleException("Invalid or missing production value in core/version.txt")

val paperVersion = "1.21.10-R0.1-SNAPSHOT"
val apiVersion = "1.21"

repositories {
    maven("https://repo.codemc.org/repository/maven-public/")
    maven("https://repo.codemc.io/repository/maven-releases/")
}

dependencies {
    paperweightDevelopmentBundle("io.papermc.paper:dev-bundle:$paperVersion")
    implementation(project(":api"))
    implementation("org.jetbrains.kotlin:kotlin-stdlib")
    implementation("com.maxmind.geoip2:geoip2:4.2.0")
    implementation("org.mongodb:mongodb-driver-sync:5.6.4")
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

kotlin {
    jvmToolchain(21)
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_21)
}

configurations.configureEach {
    exclude(group = "org.bukkit", module = "bukkit")
    exclude(group = "org.spigotmc", module = "spigot-api")
    resolutionStrategy.force("io.papermc.paper:paper-api:$paperVersion")
}

tasks.matching { it.name in setOf("assemble", "build", "jar", "shadowJar") }.configureEach {
    doFirst {
        check(productionBuild) {
            "Core packaging task '$name' is blocked: set production=true in core/version.txt for an official build."
        }
    }
}

tasks.processResources {
    val props = mapOf("projectVersion" to project.version.toString(), "apiVersion" to apiVersion)
    inputs.properties(props)
    filteringCharset = "UTF-8"
    filesMatching(listOf("plugin.yml", "*.yml")) { expand(props) }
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
    archiveFileName.set("LazzEngine-${project.version}.jar")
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

val coreLibJar by tasks.registering(Jar::class) {
    group = "build"
    description = "Builds the legacy Core compile artifact used by older integration fixtures."
    archiveFileName.set("core-lib.jar")
    destinationDirectory.set(rootProject.layout.projectDirectory.dir("libs"))
    dependsOn(tasks.named("classes"), ":api:classes")
    from(sourceSets.main.get().output)
    from(project(":api").layout.buildDirectory.dir("classes/kotlin/main"))
}

/**
 * Copies the most recent official Core JAR to the local test server's plugins folder.
 * Override the destination with -PlocalServerPluginsDir=<path> if needed.
 */
val localServerPluginsDir = providers.gradleProperty("localServerPluginsDir")
    .orElse(providers.environmentVariable("LAZZENGINE_TEST_PLUGINS_DIR"))

val deployLocalCoreJar by tasks.registering {
    group = "deployment"
    description = "Copies the latest built Core JAR to the local server plugins folder"
    dependsOn(tasks.shadowJar)
    outputs.upToDateWhen { false }

    doLast {
        check(localServerPluginsDir.isPresent) {
            "Set -PlocalServerPluginsDir=<plugins-folder> or LAZZENGINE_TEST_PLUGINS_DIR to deploy the Core JAR."
        }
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
