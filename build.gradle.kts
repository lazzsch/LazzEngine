import org.gradle.api.Project
import org.gradle.api.tasks.bundling.Jar
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import java.io.File

plugins {
    kotlin("jvm") version "2.3.20"
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.21" apply false
}
group = "net.lazz"

// ===== CONFIG GLOBAL =====
extra.apply {
    set("javaVersion", 21)
    set("paperVersion", "1.21.10-R0.1-SNAPSHOT")
    // 1.21 is accepted by Paper 1.21.8 and 1.21.10. Compilation still targets 1.21.10.
    set("apiVersion", "1.21")
    set("coreDir", "E:/Principal/DevMine/voxymc/Minecraft_Testes/plugins")
    set("moduleDir", "E:/Principal/DevMine/voxymc/Minecraft_Testes/plugins/LazzEngine/modules")
}

// ===== VERSIONAMENTO =====

fun getVersionFile(project: Project): File {
    val file = File(project.projectDir, "version.txt")
    if (!file.exists()) writeVersionConfig(file, VersionConfig())
    return file
}

data class VersionConfig(
    val version: String = "0.0.1",
    val production: Boolean = false
)

fun writeVersionConfig(file: File, config: VersionConfig) {
    file.writeText(
        """
        version=${config.version}
        production=${config.production}
        """.trimIndent()
    )
}

fun writeVersionConfig(project: Project, config: VersionConfig) {
    writeVersionConfig(getVersionFile(project), config)
}

fun readVersionConfig(file: File): VersionConfig {
    if (!file.exists()) {
        val default = VersionConfig()
        writeVersionConfig(file, default)
        return default
    }

    val content = file.readText().trim()

    if (content.isBlank()) {
        val default = VersionConfig()
        writeVersionConfig(file, default)
        return default
    }

    if (!content.contains("=") && !content.contains(":")) {
        return VersionConfig(version = content, production = false)
    }

    val values = mutableMapOf<String, String>()

    content.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .forEach { line ->
            val separator = when {
                line.contains("=") -> "="
                line.contains(":") -> ":"
                else -> null
            } ?: return@forEach

            val parts = line.split(separator, limit = 2)
            if (parts.size != 2) return@forEach

            values[parts[0].trim().lowercase()] = parts[1].trim()
        }

    val version = values["version"]
        ?.takeIf { it.isNotBlank() }
        ?: content.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
        ?: "0.0.1"

    val production = when (values["production"] ?: values["producion"]) {
        "true" -> true
        "false" -> false
        null, "" -> false
        else -> throw GradleException("Valor invalido para production em ${file.absolutePath}")
    }

    return VersionConfig(version = version, production = production)
}

fun readVersionConfig(project: Project): VersionConfig {
    return readVersionConfig(getVersionFile(project))
}

fun readCurrentVersion(project: Project): String {
    return readVersionConfig(project).version
}

fun isProductionEnabled(project: Project): Boolean {
    return readVersionConfig(project).production
}

fun requireProductionEnabled(project: Project, taskName: String) {
    if (!isProductionEnabled(project)) {
        throw GradleException(
            "Build bloqueado para ${project.path} no task $taskName: version.txt com production=false."
        )
    }
}

fun isProductionBlockedTask(taskName: String): Boolean {
    return taskName in setOf(
        "assemble",
        "build",
        "jar",
        "shadowJar"
    )
}

fun isManagedProject(project: Project): Boolean {
    return project.path == ":core"
}

fun getProductionProjects(
    includeCore: Boolean = true,
    includeModules: Boolean = true
): List<Project> {
    return subprojects.filter { project ->
        if (!isManagedProject(project)) return@filter false
        if (!includeCore && project.path == ":core") return@filter false
        if (!includeModules && project.path.startsWith(":modules:")) return@filter false
        isProductionEnabled(project)
    }
}

fun buildTaskPath(project: Project, taskName: String): String {
    return "${project.path}:$taskName"
}

enum class BumpType {
    PATCH,
    MINOR,
    MAJOR
}

data class SemVersion(
    val major: Int,
    val minor: Int,
    val patch: Int
) {
    override fun toString(): String = "$major.$minor.$patch"
}

fun parseVersion(version: String): SemVersion {
    val cleaned = version.trim().ifBlank { "0.0.1" }
    val rawParts = cleaned.split(".")

    require(rawParts.size <= 3) { "Versão inválida: $version" }

    val parts = rawParts
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toMutableList()

    while (parts.size < 3) {
        parts.add("0")
    }

    val major = parts[0].toIntOrNull()
        ?: throw IllegalArgumentException("Versão inválida: $version")
    val minor = parts[1].toIntOrNull()
        ?: throw IllegalArgumentException("Versão inválida: $version")
    val patch = parts[2].toIntOrNull()
        ?: throw IllegalArgumentException("Versão inválida: $version")

    return SemVersion(major, minor, patch)
}

fun resolveBumpType(value: String?): BumpType {
    return when (value?.trim()?.lowercase()) {
        null, "", "patch" -> BumpType.PATCH
        "minor" -> BumpType.MINOR
        "major" -> BumpType.MAJOR
        else -> throw GradleException("Tipo de versão inválido: $value. Use patch, minor ou major.")
    }
}

fun bumpVersion(version: String, type: BumpType): String {
    val current = parseVersion(version)

    val next = when (type) {
        BumpType.PATCH -> when {
            current.patch < 9 -> current.copy(patch = current.patch + 1)
            current.minor < 9 -> current.copy(minor = current.minor + 1, patch = 0)
            else -> current.copy(major = current.major + 1, minor = 0, patch = 0)
        }
        BumpType.MINOR -> current.copy(minor = current.minor + 1, patch = 0)
        BumpType.MAJOR -> current.copy(major = current.major + 1, minor = 0, patch = 0)
    }

    return next.toString()
}

// ===== CONFIG SUBPROJECTS =====

subprojects {

    if (project.path == ":modules") {
        return@subprojects
    }

    if (project.path == ":core" || project.path.startsWith(":modules:")) {

        apply(plugin = "org.jetbrains.kotlin.jvm")

        val isCore = project.path == ":core"

        // Mantem a versao sempre definida para tasks de build.
        // Quando production=false, deixamos compilar para dependencias locais e bloqueamos apenas o empacotamento final.
        project.version = readCurrentVersion(project)

        if (isCore) {
            apply(plugin = "io.papermc.paperweight.userdev")
        }

        repositories {
            mavenCentral()
            maven("https://repo.papermc.io/repository/maven-public/")
        }

        extensions.configure<KotlinJvmProjectExtension> {
            jvmToolchain(rootProject.extra["javaVersion"].toString().toInt())
        }

        tasks.withType<KotlinCompile>().configureEach {
            compilerOptions {
                jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
            }
        }

        tasks.matching { isProductionBlockedTask(it.name) }.configureEach {
            doFirst {
                requireProductionEnabled(project, name)
            }
        }

        // ================= DEPENDÊNCIAS =================

        dependencies {

            if (isCore) {

                add("paperweightDevelopmentBundle", "io.papermc.paper:dev-bundle:${rootProject.extra["paperVersion"]}")
                add("implementation", "org.jetbrains.kotlin:kotlin-stdlib")

                add("implementation", "com.maxmind.geoip2:geoip2:4.2.0")
                add("implementation", "org.mongodb:mongodb-driver-sync:5.6.4")

            } else {

                val coreLib = file("${rootProject.projectDir}/libs/core-lib.jar")

                if (coreLib.exists()) {
                    add("compileOnly", files(coreLib))
                } else {
                    add("compileOnly", project(":core"))
                }

                // ✅ ÚNICA API PERMITIDA
                add("compileOnly", "io.papermc.paper:paper-api:${rootProject.extra["paperVersion"]}")

                add("implementation", "org.jetbrains.kotlin:kotlin-stdlib")
            }
        }

        // ================= 🔥 RESOLUÇÃO GLOBAL (FIX CONFLITO) =================

        configurations.all {

            // ❌ REMOVE APIs CONFLITANTES
            exclude(group = "org.bukkit", module = "bukkit")
            exclude(group = "org.spigotmc", module = "spigot-api")

            // ✅ FORÇA PAPER API
            resolutionStrategy {
                force("io.papermc.paper:paper-api:${rootProject.extra["paperVersion"]}")
            }
        }

        // ================= JAR =================

        tasks.withType<Jar>().configureEach {

            dependsOn(rootProject.tasks.named("resolveAllVersions"))

            outputs.upToDateWhen { false }

            archiveFileName.set(
                provider {
                    if (isCore)
                        "${rootProject.name}-${project.version}.jar"
                    else
                        "${project.name}.jar"
                }
            )

            destinationDirectory.set(
                if (isCore)
                    file(rootProject.extra["coreDir"] as String)
                else
                    file(rootProject.extra["moduleDir"] as String)
            )
        }

        // ================= CORE LIB =================

        if (isCore) {

            tasks.register<Jar>("coreLibJar") {

                dependsOn("classes")
                dependsOn(":api:classes")

                archiveFileName.set("core-lib.jar")

                from(sourceSets.main.get().output)
                from(project(":api").layout.buildDirectory.dir("classes/kotlin/main"))

                destinationDirectory.set(file("${rootProject.projectDir}/libs"))

                doLast {
                    println("✔ Core lib gerado em /libs/core-lib.jar")
                }
            }

            tasks.named("build") {
                dependsOn("coreLibJar")
            }
        }

        // ================= DEPENDÊNCIA CORE =================

        if (!isCore && project.path.startsWith(":modules:")) {
            tasks.named("compileKotlin").configure {
                dependsOn(":core:coreLibJar")
            }
        }

        // ================= PROCESS RESOURCES =================

        tasks.withType<ProcessResources>().configureEach {

            dependsOn(rootProject.tasks.named("resolveAllVersions"))

            val props = mapOf(
                "projectVersion" to provider { project.version.toString() },
                "apiVersion" to rootProject.extra["apiVersion"].toString()
            )

            inputs.properties(props)

            filteringCharset = "UTF-8"

            filesMatching(listOf("plugin.yml", "*.yml")) {

                expand(
                    mapOf(
                        "projectVersion" to project.version.toString(),
                        "apiVersion" to rootProject.extra["apiVersion"].toString()
                    )
                )
            }

            outputs.upToDateWhen { false }
        }
    }
}

// ===== VERSIONAMENTO GLOBAL (FIX FINAL) =====

tasks.register("resolveAllVersions") {

    doFirst {

        val props = gradle.startParameter.projectProperties
        val requestedTasks = gradle.startParameter.taskNames

        val skipVersion = props["skipVersion"] == "true"
        val autoBump = props["autoBump"] == "true"
        val bumpType = resolveBumpType(props["bumpType"])

        println("resolveAllVersions -> skipVersion=$skipVersion | autoBump=$autoBump | bumpType=$bumpType")
        println("Tasks: $requestedTasks")

        val selectedProjects = subprojects
            .filter { project ->
                if (!isManagedProject(project)) {
                    return@filter false
                }

                val isCore = project.path == ":core"
                val isModule = project.path.startsWith(":modules:")

                // build completo
                if (requestedTasks.any { it == "build" || it == "buildModules" }) {
                    return@filter isCore || isModule
                }

                if (requestedTasks.any { it.contains(":core") }) {
                    return@filter isCore
                }

                if (requestedTasks.any { it.contains(":modules:") }) {
                    return@filter requestedTasks.any { it.contains(project.path) }
                }

                false
            }
        val productionProjects = selectedProjects.filter { isProductionEnabled(it) }
        val skippedProjects = selectedProjects.filterNot { isProductionEnabled(it) }

        skippedProjects.forEach { project ->
            println("${project.name} ignorado -> production=false")
        }

        productionProjects.forEach { project ->
                val currentConfig = readVersionConfig(project)
                val current = currentConfig.version

                when {
                    skipVersion -> {
                        project.version = current
                    }

                    autoBump -> {
                        val next = bumpVersion(current, bumpType)
                        writeVersionConfig(project, currentConfig.copy(version = next))
                        project.version = next
                    }

                    else -> {
                        project.version = current
                    }
                }

                println("${project.name} versao -> ${project.version}")
            }
    }
}

gradle.projectsEvaluated {
    tasks.matching { it.name == "build" }.configureEach {
        dependsOn("resolveAllVersions")
    }
}

// ================= BUILD MODULES =================

tasks.register("buildModules") {

    dependsOn(
        provider {
            getProductionProjects(includeCore = false, includeModules = true)
                .map { buildTaskPath(it, "jar") }
        }
    )

    doLast {
        throw GradleException(
            "Modules are external projects now. Build them in their own Gradle project and copy the jar to plugins/LazzEngine/modules."
        )

        getProductionProjects(includeCore = false, includeModules = true)
            .forEach { project ->

                val jarTask = project.tasks.named("jar").get() as Jar
                val jarFile = jarTask.archiveFile.get().asFile

                if (!jarFile.exists()) {
                    throw GradleException("Jar nao encontrado: ${jarFile.absolutePath}")
                }

                println("✔ Modulo OK: ${jarFile.name}")
            }
    }
}

// ================= VERSION TASK =================

tasks.register("bumpVersion") {
    doLast {
        val bumpType = resolveBumpType(findProperty("bumpType")?.toString())
        val newVersion = bumpVersionHelper(project, bumpType)
        println("Nova versao: $newVersion")
    }
}

// ================= CREATE MODULE =================

tasks.register("createModuleApi") {

    doLast {
        throw GradleException(
            "Modules are external projects now. Create a separate Gradle project and depend on libs/core-lib.jar. See docs/external-modules.md."
        )

        val inputName = (project.findProperty("moduleName")
            ?: project.findProperty("module")
            ?: project.findProperty("m"))?.toString()
            ?: throw GradleException("Use: -Pm=NomeDoModulo")

        val moduleName = inputName.replaceFirstChar { it.uppercase() }
        val pkg = inputName.lowercase()

        val baseDir = file("modules/$pkg")

        if (baseDir.exists()) {
            throw GradleException("Modulo ja existe: $pkg")
        }

        println("Criando módulo API: $moduleName")

        val kotlinDir = File(baseDir, "src/main/kotlin/net/lazz/modules/$pkg")
        val messageDir = File(baseDir, "src/main/resources/$pkg/messages")
        val configDir = File(baseDir, "src/main/resources/$pkg")
        val resourceDir = File(baseDir, "src/main/resources")

        kotlinDir.mkdirs()
        messageDir.mkdirs()

        // Lang
        File(messageDir, "en_us.json").writeText(
            """
            {
              "user_loaded": "&aUser loaded successfully: {loaded}",
              "join_message": "&eWelcome to the server, {player}!",
              "balance": "&aYour balance: &f{amount}"
            }
            """.trimIndent()
        )

        File(messageDir, "pt_br.json").writeText(
            """
            {
              "user_loaded": "&aUsuário carregado com sucesso: {loaded}",
              "join_message": "&eBem-vindo ao servidor, {player}!",
              "balance": "&aSeu saldo: &f{amount}"
            }
            """.trimIndent()
        )

        // config
        File(configDir, "config.yml").writeText(
            """
            join-message: true
            start-balance: 1000
            """.trimIndent()
        )

        // version
        writeVersionConfig(
            File(baseDir, "version.txt"),
            VersionConfig(version = "0.0.1", production = true)
        )

        File(baseDir, "build.gradle.kts").writeText(
            """
            repositories {}
            dependencies {}
            """.trimIndent()
        )

        // MODULE
        File(kotlinDir, "${moduleName}Module.kt").writeText(
            """
            package net.lazz.modules.$pkg

            import net.lazz.core.Core
            import net.lazz.core.services.module.AbstractModule
            import net.lazz.core.services.module.ModuleService

            class ${moduleName}Module(
                plugin: Core,
                private val manager: ModuleService
            ) : AbstractModule(
                plugin = plugin,
                id = "$pkg"
            ) {

                override fun onEnable() {
                    manager.registerMenuButton(id, ConfigMenuButton())
                }

                override fun onDisable() {
                    super.onDisable()
                }
            }
            """.trimIndent()
        )

        // SERVICE API
        File(kotlinDir, "${moduleName}Service.kt").writeText(
            """
            package net.lazz.modules.$pkg

            import net.lazz.core.services.file.FileService
            import net.lazz.core.services.module.api.ModuleCallable
            import net.lazz.core.services.module.api.annotation.ModuleAPI
            import net.lazz.core.services.user.UserService
            import java.util.UUID

            @ModuleAPI("${pkg}service")
            class ${moduleName}Service(
                private val userService: UserService,
                private val fileService: FileService
            ) : ModuleCallable {

                private val config = fileService.getYaml("modules/$pkg/config.yml")

                fun get(uuid: UUID): Int {
                    val user = userService.getLoaded(uuid) ?: return 0
                    return user.getOrThrow<${moduleName}Data>().balance
                }

                fun add(uuid: UUID, value: Int) {
                    val user = userService.getLoaded(uuid) ?: return
                    val money = user.getOrThrow<${moduleName}Data>()
                    money.balance += value
                }

                fun set(uuid: UUID, value: Int) {
                    val user = userService.getLoaded(uuid) ?: return
                    val money = user.getOrThrow<${moduleName}Data>()
                    money.balance = value
                }

                fun getStartBalance(): Int {
                    return config.get().getInt("start-balance")
                }

                override fun call(method: String, vararg args: Any?): Any? {
                    return when (method) {
                        "get" -> get(args[0] as UUID)
                        "add" -> {
                            add(args[0] as UUID, args[1] as Int)
                            null
                        }
                        "set" -> {
                            set(args[0] as UUID, args[1] as Int)
                            null
                        }
                        else -> null
                    }
                }
            }
            """.trimIndent()
        )

        // PROVIDER
        File(kotlinDir, "${moduleName}DataProvider.kt").writeText(
            """
            package net.lazz.modules.$pkg

            import net.lazz.core.services.file.FileService
            import net.lazz.core.services.module.service.userdata.UserData
            import net.lazz.core.services.user.User
            import net.lazz.core.services.user.data.UserDataProvider
            import net.lazz.core.services.user.repository.adapter.DataDocument
            import java.util.UUID

            data class ${moduleName}Data(
                var balance: Int = 0
            )

            @UserData("$pkg")
            class MoneyDataProvider(
                fileService: FileService
            ) : UserDataProvider<${moduleName}Data> {

                private val config = fileService.getYaml("modules/$pkg/config.yml")

                override fun load(
                    uuid: UUID,
                    global: DataDocument,
                    server: DataDocument
                ): ${moduleName}Data {

                    val default = config.get().getInt("start-balance")

                    val balance = global.getInt("$pkg.balance") ?: default

                    return ${moduleName}Data(balance)
                }

                override fun save(
                    user: User,
                    data: ${moduleName}Data,
                    global: DataDocument,
                    server: DataDocument
                ) {
                    global.set("$pkg.balance", data.balance)
                }
            }
            """.trimIndent()
        )

        // ConfigMenuButton
        File(kotlinDir, "ConfigMenuButton.kt").writeText(
            """
            package net.lazz.modules.$pkg

            import net.lazz.core.services.module.ModuleService
            import net.lazz.core.services.module.menu.`interface`.ModuleMenuButton
            import org.bukkit.Material
            import org.bukkit.entity.Player
            import org.bukkit.event.inventory.ClickType
            import org.bukkit.inventory.ItemStack

            class ConfigMenuButton : ModuleMenuButton {

                override fun slot(): Int = 12

                override fun item(player: Player, moduleId: String, manager: ModuleService): ItemStack {
                    return ItemStack(Material.COMPARATOR).apply {
                        val meta = itemMeta!!
                        meta.setDisplayName("§bConfigurações")
                        meta.lore = listOf(
                            "§7Gerencie as configurações",
                            "§7do módulo.",
                            "",
                            "§eClique para abrir"
                        )
                        itemMeta = meta
                    }
                }

                override fun click(
                    player: Player,
                    moduleId: String,
                    manager: ModuleService,
                    click: ClickType
                ) {
                    player.sendMessage("§aAbrindo configurações do módulo §f${'$'}moduleId")
                }
            }
            """.trimIndent()
        )

        // COMMAND
        File(kotlinDir, "${moduleName}Command.kt").writeText(
            """
            package net.lazz.modules.$pkg

            import net.lazz.core.services.module.api.ModuleAPI
            import net.lazz.core.services.module.service.command.annotation.ModuleCommand
            import net.lazz.core.services.user.UserService
            import org.bukkit.command.CommandSender
            import org.bukkit.entity.Player
            import java.util.UUID

            @ModuleCommand(
                name = "$pkg",
                aliases = ["${pkg}test"]
            )
            class ${moduleName}Command(
                private val userService: UserService
            ) {
                private fun get(uuid: UUID) = ModuleAPI.callAs<Int>("${pkg}service", "get", uuid) ?: 0

                fun execute(sender: CommandSender, args: Array<String>) {

                    if (sender !is Player) {
                        sender.sendMessage("This command can only be run by players")
                        return
                    }

                    val user = userService.getLoaded(sender.uniqueId)
                    if (user == null || !user.loaded) {
                        sender.sendMessage("User not loaded!")
                        return
                    }

                    user.msg("$pkg", "balance", "amount" to get(sender.uniqueId))
                    user.msg("$pkg", "user_loaded","loaded" to user.loaded)
                }
            }
            """.trimIndent()
        )

        // Listener
        File(kotlinDir, "${moduleName}Listener.kt").writeText(
            """
            package net.lazz.modules.$pkg

            import net.lazz.core.services.file.FileService
            import net.lazz.core.services.module.service.listener.ModuleListener
            import net.lazz.core.services.user.UserService
            import org.bukkit.event.EventHandler
            import org.bukkit.event.Listener
            import org.bukkit.event.player.PlayerJoinEvent

            @ModuleListener
            class ${moduleName}Listener(
                private val userService: UserService,
                fileService: FileService
            ) : Listener {

                private val config = fileService.getYaml("modules/$pkg/config.yml")

                @EventHandler
                fun onJoin(event: PlayerJoinEvent) {

                    if (!config.get().getBoolean("join-message")) return

                    val user = userService.getLoaded(event.player.uniqueId)
                    if (user == null || !user.loaded) return

                    user.msg("$pkg", "join_message", "player" to event.player.name)
                }
            }
            """.trimIndent()
        )

        // YAML
        File(resourceDir, "module-$pkg.yml").writeText(
            $$"""
            id: $$pkg
            name: $$moduleName
            main: net.lazz.modules.$$pkg.$${moduleName}Module
            package: net.lazz.modules.$$pkg
            version: ${projectVersion}
            """.trimIndent()
        )

        println("Modulo API criado: $pkg")
    }
}

tasks.register("createModuleDepend") {

    doLast {
        throw GradleException(
            "Modules are external projects now. Create a separate Gradle project and import the provider API artifact. See docs/external-modules.md."
        )

        val inputName = (project.findProperty("moduleName")
            ?: project.findProperty("module")
            ?: project.findProperty("m"))?.toString()
            ?: throw GradleException("Use: -Pm=NomeDoModulo")

        val moduleName = inputName.replaceFirstChar { it.uppercase() }
        val pkg = inputName.lowercase()

        val baseDir = file("modules/$pkg")

        if (baseDir.exists()) {
            throw GradleException("Modulo ja existe: $pkg")
        }

        println("Criando modulo exemplo dependente: $moduleName")

        val kotlinDir = File(baseDir, "src/main/kotlin/net/lazz/modules/$pkg")
        val resourceDir = File(baseDir, "src/main/resources")

        kotlinDir.mkdirs()
        resourceDir.mkdirs()

        writeVersionConfig(
            File(baseDir, "version.txt"),
            VersionConfig(version = "0.0.1", production = true)
        )

        File(baseDir, "build.gradle.kts").writeText(
            """
            repositories {}
            dependencies {}
            """.trimIndent()
        )

        // MODULE
        File(kotlinDir, "${moduleName}Module.kt").writeText(
            """
            package net.lazz.modules.$pkg

            import net.lazz.core.Core
            import net.lazz.core.services.module.AbstractModule
            import net.lazz.core.services.module.service.annotation.ModuleDepend

            @ModuleDepend("idDoModule") //@ModuleSoftDepend("idDoModule")
            class ${moduleName}Module(
                plugin: Core,
            ) : AbstractModule(
                plugin = plugin,
                id = "$pkg"
            ) {

                override fun onEnable() {
                }

                override fun onDisable() {
                    super.onDisable()
                }
            }
            """.trimIndent()
        )

        // COMMAND (CONSUME API)
        File(kotlinDir, "${moduleName}Command.kt").writeText(
            $$"""
            package net.lazz.modules.$$pkg

            import net.lazz.core.services.module.api.ModuleAPI
            import net.lazz.core.services.module.service.command.annotation.ModuleCommand
            import org.bukkit.command.CommandSender
            import org.bukkit.entity.Player
            import java.util.UUID

            @ModuleCommand(
                name = "$$pkg",
                aliases = ["$${pkg}test"]
            )
            class $${moduleName}Command {

                fun execute(sender: CommandSender, args: Array<String>) {

                    if (sender !is Player) {
                        sender.sendMessage("§cApenas jogadores.")
                        return
                    }

                    val uuid: UUID = sender.uniqueId

                    // Pega valor atual
                    val value = ModuleAPI.callAs<Int>("dependencia", "get", uuid) ?: 0
                    sender.sendMessage("§aValor atual: $value")

                    // Adiciona +50
                    ModuleAPI.call("dependencia", "add", uuid, 50)

                    // Pega valor atualizado
                    val after = ModuleAPI.callAs<Int>("dependencia", "get", uuid) ?: 0
                    sender.sendMessage("§eDepois +50: $after")
                }
            }
            """.trimIndent()
        )

        // Listener
        File(kotlinDir, "${moduleName}Listener.kt").writeText(
            """
            package net.lazz.modules.$pkg

            import net.lazz.core.services.module.service.listener.ModuleListener
            import org.bukkit.event.EventHandler
            import org.bukkit.event.Listener
            import org.bukkit.event.player.PlayerJoinEvent

            @ModuleListener
            class ${moduleName}Listener : Listener {

                @EventHandler
                fun onJoin(event: PlayerJoinEvent) {
                    event.player.sendMessage("Welcome")
                }
            }
            """.trimIndent()
        )

        // YAML
        File(resourceDir, "module-$pkg.yml").writeText(
            $$"""
            id: $$pkg
            name: $$moduleName
            main: net.lazz.modules.$$pkg.$${moduleName}Module
            package: net.lazz.modules.$$pkg
            version: ${projectVersion}
            """.trimIndent()
        )

        println("Modulo dependente criado: $pkg")
    }
}

// ================= HELPER =================

fun runWithLoading(title: String, command: List<String>) {
    println("\n$title...\n")

    val process = ProcessBuilder(command)
        .redirectErrorStream(true)
        .start()

    val start = System.currentTimeMillis()

    process.inputStream.bufferedReader().use { reader ->
        reader.lineSequence().forEach { println(it) }
    }

    val result = process.waitFor()
    val time = (System.currentTimeMillis() - start) / 1000.0

    if (result == 0) {
        println("\n$title finalizado com sucesso (${time}s)\n")
        return
    }

    throw GradleException("Erro ao executar $title (code $result) (${time}s)")
}

fun gradleCommand(vararg args: String): List<String> {
    val isWindows = System.getProperty("os.name").lowercase().contains("win")

    return if (isWindows) {
        listOf("cmd", "/c", "gradlew.bat", *args)
    } else {
        listOf("./gradlew", *args)
    }
}

fun ask(q: String): String {
    val console = System.console()
    return if (console != null) {
        console.readLine(q)?.trim().orEmpty()
    } else {
        print(q)
        System.out.flush()
        val reader = System.`in`.bufferedReader()
        reader.readLine()?.trim().orEmpty()
    }
}

fun choose(title: String, options: List<String>): Int {
    println("\n$title\n")
    options.forEachIndexed { i, opt -> println("${i + 1}. $opt") }
    return ask("\nEscolha: ").toIntOrNull() ?: -1
}

fun askBumpType(default: BumpType = BumpType.PATCH): BumpType {
    val options = listOf(
        "PATCH (${default.name.lowercase()} padrao)",
        "MINOR",
        "MAJOR"
    )

    return when (choose("Tipo de versao:", options)) {
        1 -> BumpType.PATCH
        2 -> BumpType.MINOR
        3 -> BumpType.MAJOR
        else -> default
    }
}

// ================= EXEC =================

fun execTask(task: Task) {
    task.actions.forEach { it.execute(task) }
}

// ================= VERSION =================

fun bumpVersionHelper(project: Project, type: BumpType = BumpType.PATCH): String {

    val config = readVersionConfig(project)
    val current = config.version
    val newVersion = bumpVersion(current, type)

    writeVersionConfig(project, config.copy(version = newVersion))

    println("bumpVersionHelper [$type] -> $current -> $newVersion")

    return newVersion
}

// ================= CHANGELOG =================

fun updateGlobalChangelog(
    version: String,
    type: String,
    desc: String,
    isCore: Boolean,
    module: String?
) {
    val file = File("CHANGELOG.md")
    if (!file.exists()) file.writeText("# Changelog\n")

    val content = file.readText()

    val header = "## v$version"
    val section = if (isCore) "### Core" else "### Modules"

    val entry = if (isCore) {
        "- $type: $desc"
    } else {
        "- ${module}: $type $desc"
    }

    val newContent = if (!content.contains(header)) {
        "$content\n$header\n\n$section\n$entry\n"
    } else {
        content.replace(header, "$header\n\n$section\n$entry")
    }

    file.writeText(newContent)
}

// ================= COMMIT =================

fun getChangedFiles(): List<String> {
    val process = ProcessBuilder("git", "status", "--porcelain")
        .redirectErrorStream(true)
        .start()

    val files = mutableListOf<String>()

    process.inputStream.bufferedReader().useLines { lines ->
        lines.forEach { line ->
            val file = line.substring(3)
            files.add(file)
        }
    }

    process.waitFor()
    return files
}

fun selectFiles(files: List<String>): List<String> {
    val selected = mutableListOf<String>()

    println("\nArquivos modificados:\n")

    files.forEachIndexed { i, file ->
        val input = ask("[${i + 1}] $file (y/n): ").lowercase()
        if (input == "y" || input == "s") {
            selected.add(file)
        }
    }

    return selected
}

fun commit() {

    val files = getChangedFiles()

    if (files.isEmpty()) {
        println("Nenhuma alteração encontrada.")
        return
    }

    val selected = selectFiles(files)

    if (selected.isEmpty()) {
        println("Nenhum arquivo selecionado.")
        return
    }

    val types = listOf("feat", "fix", "refactor", "perf", "docs", "style", "test", "chore")

    val type = types.getOrNull(choose("Tipo:", types) - 1) ?: return
    val desc = ask("Descricao: ")

    if (desc.isBlank()) return println("Descricao obrigatoria")

    val isCore = selected.any { it.startsWith("core") }

    val moduleName = selected
        .find { it.startsWith("modules/") }
        ?.split("/")
        ?.getOrNull(1)

    val bumpType = askBumpType()

    // VERSION
    val projectDir = when {
        isCore -> File("core")
        moduleName != null -> File("modules/$moduleName")
        else -> File(".")
    }

    val projectVersionFile = File(projectDir, "version.txt")
    val currentConfig = readVersionConfig(projectVersionFile)
    val newVersion = bumpVersion(currentConfig.version, bumpType)
    writeVersionConfig(projectVersionFile, currentConfig.copy(version = newVersion))

    println("Nova versao [$bumpType]: $newVersion")

    // CHANGELOG AUTO
    val changes = selected.joinToString("\n") { "- $it" }
    updateGlobalChangelog(newVersion, type, changes, isCore, moduleName)

    val finalMsg = if (moduleName != null) {
        "$type($moduleName): $desc"
    } else {
        "$type: $desc"
    }

    // ADD APENAS SELECIONADOS
    selected.forEach {
        runWithLoading("Git add $it", listOf("git", "add", it))
    }

    runWithLoading("Git commit", listOf("git", "commit", "-m", finalMsg))
    runWithLoading("Git push", listOf("git", "push"))

    println("Commit realizado com sucesso")
}

// ================= RELEASE =================

fun release(project: Project) {

    val coreVersionFile = File("core/version.txt")
    if (!coreVersionFile.exists()) {
        println("Core version.txt nao encontrado")
        return
    }

    val version = readVersionConfig(coreVersionFile).version

    println("\nCriando release v$version\n")

    runWithLoading("Criando tag", listOf("git", "tag", "v$version"))
    runWithLoading("Enviando tag", listOf("git", "push", "origin", "v$version"))

    println("Release criada com sucesso")
}

// ================= CREATE MODULE =================

fun createModule(project: Project) {
    println("Modulos agora sao projetos externos ao LazzEngine.")
    println("Crie um novo projeto Gradle fora deste repositorio e use libs/core-lib.jar como compileOnly.")
    println("Guia: docs/external-modules.md")
    return

    println("Tipo de modulo:")
    println("1 - API (fornece servico)")
    println("2 - Dependente (usa outro modulo)")

    val type = ask("Escolha (1/2): ").trim()

    val name = ask("Nome do modulo: ").trim()
    if (name.isBlank()) return println("Nome invalido")

    project.extensions.extraProperties.set("module", name)

    when (type) {

        "1" -> {
            val task = project.tasks.getByName("createModuleApi")
            execTask(task)

            println("Modulo API criado com sucesso: $name")
        }

        "2" -> {
            val task = project.tasks.getByName("createModuleDepend")
            execTask(task)

            println("Modulo dependente criado com sucesso: $name")
        }

        else -> {
            println("Tipo invalido")
        }
    }
}


// ================= BUMP =================

fun bumpCore(project: Project) {
    val core = project.findProject(":core") ?: return
    val version = bumpVersionHelper(core, askBumpType())
    println("Nova versao core: $version")
}

fun bumpModule(project: Project) {
    val name = ask("Modulo: ")
    val module = project.findProject(":modules:${name.lowercase()}") ?: return
    val version = bumpVersionHelper(module, askBumpType())
    println("Nova versao modulo: $version")
}

fun requireProductionForHelper(project: Project, label: String): Boolean {
    if (isProductionEnabled(project)) {
        return true
    }

    println("$label ignorado: production=false em ${project.path}/version.txt")
    return false
}

// ================= MENU =================

fun runHelper(project: Project) {

    println("\n[LazzEngine Helper]\n")

    when (choose("Selecione uma opcao:", listOf(
        "Commit",
        "Criar modulo",
        "Build completo",
        "Build apenas core",
        "Build modulo especifico",
    ))) {

        1 -> commit()
        2 -> createModule(project)

        3 -> {
            val noVersion = ask("Sem versionamento? (s/n): ").lowercase() == "s"
            val flags = mutableListOf<String>()

            if (noVersion) {
                flags.add("-PskipVersion=true")
            } else {
                flags.add("-PautoBump=true")
                flags.add("-PbumpType=${askBumpType().name.lowercase()}")
            }

            val buildTasks = getProductionProjects(includeCore = true, includeModules = true)
                .flatMap { project ->
                    when (project.path) {
                        ":core" -> listOf(buildTaskPath(project, "shadowJar"), buildTaskPath(project, "coreLibJar"))
                        else -> listOf(buildTaskPath(project, "jar"))
                    }
                }

            if (buildTasks.isEmpty()) {
                println("Nenhum projeto com production=true para compilar.")
                return
            }

            runWithLoading(
                "Build completo",
                gradleCommand(*buildTasks.toTypedArray(), *flags.toTypedArray())
            )
        }

        4 -> {
            val core = project.findProject(":core") ?: return
            val coreProduction = isProductionEnabled(core)

            if (!coreProduction) {
                println("Core com production=false: vou gerar apenas core-lib.jar para uso dos módulos.")
            }

            val noVersion = if (coreProduction) {
                ask("Sem versionamento? (s/n): ").lowercase() == "s"
            } else {
                true
            }

            val flags = mutableListOf<String>()

            if (noVersion) {
                flags.add("-PskipVersion=true")
            } else {
                flags.add("-PautoBump=true")
                flags.add("-PbumpType=${askBumpType().name.lowercase()}")
            }

            runWithLoading(
                if (coreProduction) "Build core" else "Build core lib",
                gradleCommand(
                    if (coreProduction) ":core:shadowJar" else ":core:coreLibJar",
                    *flags.toTypedArray()
                )
            )
        }

        5 -> {
            val name = ask("Modulo: ")
            if (name.isBlank()) {
                println("Nome invalido")
                return
            }

            val module = project.findProject(":modules:${name.lowercase()}") ?: run {
                println("Modulo nao encontrado: $name")
                return
            }

            if (!requireProductionForHelper(module, "Build modulo")) return

            val noVersion = ask("Sem versionamento? (s/n): ").lowercase() == "s"
            val flags = mutableListOf<String>()

            if (noVersion) {
                flags.add("-PskipVersion=true")
            } else {
                flags.add("-PautoBump=true")
                flags.add("-PbumpType=${askBumpType().name.lowercase()}")
            }

            runWithLoading(
                "Build core lib",
                gradleCommand(":core:coreLibJar")
            )

            runWithLoading(
                "Build modulo $name",
                gradleCommand("${module.path}:jar", *flags.toTypedArray())
            )
        }

        else -> println("Opcao invalida")
    }
}

tasks.register("helper") {
    doLast {
        runHelper(project)
    }
}
