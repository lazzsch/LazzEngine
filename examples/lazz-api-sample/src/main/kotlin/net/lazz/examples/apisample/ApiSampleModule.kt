package net.lazz.examples.apisample

import net.lazz.api.LazzEngine
import net.lazz.api.command.ModuleCommand
import net.lazz.api.diagnostics.DiagnosticSeverity
import net.lazz.api.diagnostics.HealthCheckResult
import net.lazz.api.diagnostics.HealthStatus
import net.lazz.api.service.FileServiceApi
import net.lazz.api.service.TaskServiceApi
import net.lazz.api.service.UserServiceApi
import net.lazz.api.service.DatabaseServiceApi
import net.lazz.api.service.LanguageServiceApi
import net.lazz.api.service.SmartInventorySlotApi
import net.lazz.api.service.UserDataProviderApi
import net.lazz.api.service.UserApi
import net.lazz.api.service.DataDocumentApi
import net.lazz.api.service.GeoIPServiceApi
import net.lazz.api.service.LogServiceApi
import net.lazz.api.service.ModuleServiceApi
import net.lazz.api.service.RestartServiceApi
import net.lazz.api.module.AbstractModule
import net.lazz.api.module.ModuleContext
import net.lazz.api.module.state.ModuleStatePolicy
import net.lazz.api.module.state.ModuleStateSnapshot
import net.lazz.api.module.state.StatefulModule
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import java.time.Duration
import java.util.UUID

/**
 * Sample built exclusively against `lazzengine-api.jar`. It must never import
 * `net.lazz.core.*`; the Core supplies the context and adapters at runtime.
 */
class ApiSampleModule(
    private val lazzEngine: LazzEngine,
    context: ModuleContext,
    private val files: FileServiceApi,
    private val tasks: TaskServiceApi,
    private val users: UserServiceApi
) : AbstractModule(id = "lazzapisample", context = context), StatefulModule {

    override val statePolicy: ModuleStatePolicy
        get() = if (java.io.File(lazzEngine.dataDirectory, "apisample-strict").exists()) {
            ModuleStatePolicy.STRICT
        } else {
            ModuleStatePolicy.BEST_EFFORT
        }

    override fun onEnable() {
        files.getYaml("apisample.yml").ensureDefaults()
        val sampleValue = context.withService(net.lazz.examples.apisample.api.SampleApi::class.java) { it.value() }

        // Real database CRUD through the API's provider-neutral collection/document contract.
        context.withService(DatabaseServiceApi::class.java) { database ->
            val collection = database.getCollection("lazz_api_sample")
            val document = collection.find("status") ?: database.createDocument(mapOf("message" to "api-only"))
            if (collection.find("status") == null) collection.insert("status", document)
            else {
                document.set("message", "api-only")
                collection.update("status", document)
            }
        }
        context.withService(LanguageServiceApi::class.java) { language ->
            language.getMessage(context.moduleId, language.defaultLanguage, "sample.ready")
        }
        context.withService(GeoIPServiceApi::class.java) { geo ->
            geo.getLanguageByIP("127.0.0.1", "en")
        }
        context.withService(RestartServiceApi::class.java) { restart ->
            restart.isRestarting()
            restart.isJoinBlocked()
            restart.isAutoRestartEnabled()
            restart.getNextScheduledRestart()
        }
        context.withService(ModuleServiceApi::class.java) { modules ->
            modules.isLoaded("lazzapisample")
            modules.isEnabled("lazzapisample")
            modules.healthReport()
        }
        context.withService(LogServiceApi::class.java) { log ->
            log.info("ApiSample", "Native LogServiceApi is available")
        }

        context.registerUserDataProvider("apisample", SampleProfile::class.java, object : UserDataProviderApi<SampleProfile> {
            override fun load(uuid: UUID, global: DataDocumentApi, server: DataDocumentApi) =
                SampleProfile(global.getInt("apisample.points") ?: 0)
            override fun save(user: UserApi, data: SampleProfile, global: DataDocumentApi, server: DataDocumentApi) {
                global.set("apisample.points", data.points)
            }
        })

        Bukkit.getOnlinePlayers().firstOrNull()?.let { player ->
            val inventory = context.createSmartInventory(
                holderName = "api-sample",
                title = "API only sample",
                player = player,
                items = emptyList(),
                rows = 3
            )
            inventory.setCustomItem(13, ItemStack(Material.PAPER)) { context.logger.info("API SmartInventory click") }
            inventory.open()
        }

        tasks.runSync("api-sample-ready") {
            context.logger.info("API sample native services users=${users.getAll().size} sample=$sampleValue")
        }
        context.logger.info("API sample enabled via ${lazzEngine.plugin.name}")

        context.diagnostics.reportHealth(
            service = "ApiSampleHealth",
            status = HealthStatus.HEALTHY,
            message = "API sample diagnostics ready"
        )
        context.diagnostics.registerHealthCheck(
            id = "apisample-health",
            interval = Duration.ofSeconds(30)
        ) {
            val marker = java.io.File(lazzEngine.dataDirectory, "apisample-health-fail")
            if (marker.exists()) {
                HealthCheckResult.degraded("API sample health marker is present")
            } else {
                HealthCheckResult.healthy("API sample health check is healthy")
            }
        }

        registerCommands(ModuleCommand { registry ->
            registry.command("lazzapisample") {
                permission = "lazzapisample.use"
                executesCtx { ctx -> handleDiagnostics(ctx.sender, ctx.rawArgs) }
            }
            registry.command("lazzapitest") {
                permission = "lazzapisample.use"
                argument("action", net.lazz.api.command.ModuleArgType.STRING) {
                    suggestions("warning", "error", "critical", "repeat", "health", "recover", "fail", "taskfail")
                }
                executesCtx { ctx -> handleDiagnostics(ctx.sender, ctx.rawArgs) }
            }
        })
    }

    private fun handleDiagnostics(sender: org.bukkit.command.CommandSender, rawArgs: Array<String>) {
        when (rawArgs.firstOrNull()?.lowercase()) {
            "warning" -> {
                context.diagnostics.report(
                    DiagnosticSeverity.WARNING,
                    "API sample warning requested by administrator",
                    service = "ApiSampleDiagnostics",
                    operation = "warning",
                    attributes = mapOf("source" to "integration")
                )
                sender.sendMessage("API-SAMPLE warning reported")
            }

            "error" -> {
                context.diagnostics.report(
                    DiagnosticSeverity.ERROR,
                    "API sample error requested by administrator",
                    service = "ApiSampleDiagnostics",
                    operation = "error",
                    throwable = IllegalStateException("INTENTIONAL API sample error"),
                    attributes = mapOf("source" to "integration")
                )
                sender.sendMessage("API-SAMPLE error reported")
            }

            "critical" -> {
                context.diagnostics.report(
                    DiagnosticSeverity.CRITICAL,
                    "API sample critical requested by administrator",
                    service = "ApiSampleDiagnostics",
                    operation = "critical",
                    throwable = IllegalStateException("INTENTIONAL API sample critical"),
                    attributes = mapOf("source" to "integration")
                )
                sender.sendMessage("API-SAMPLE critical reported")
            }

            "repeat" -> {
                val count = rawArgs.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 2_000) ?: 100
                repeat(count) { index ->
                    context.diagnostics.report(
                        DiagnosticSeverity.ERROR,
                        "Repeated API sample failure request=$index",
                        service = "ApiSampleDiagnostics",
                        operation = "repeat",
                        throwable = IllegalArgumentException("INTENTIONAL repeated failure id=$index"),
                        attributes = mapOf("iteration" to index)
                    )
                }
                sender.sendMessage("API-SAMPLE repeated=$count reported")
            }

            "health" -> {
                java.io.File(lazzEngine.dataDirectory, "apisample-health-fail").writeText("1")
                context.diagnostics.reportHealth(
                    service = "ApiSampleHealth",
                    status = HealthStatus.DEGRADED,
                    message = "API sample degraded by administrator"
                )
                sender.sendMessage("API-SAMPLE health=DEGRADED")
            }

            "recover" -> {
                java.io.File(lazzEngine.dataDirectory, "apisample-health-fail").delete()
                context.diagnostics.reportHealth(
                    service = "ApiSampleHealth",
                    status = HealthStatus.HEALTHY,
                    message = "API sample recovered"
                )
                sender.sendMessage("API-SAMPLE health=HEALTHY")
            }

            "fail" -> throw IllegalStateException("INTENTIONAL API sample command failure")

            "taskfail" -> {
                tasks.runAsync("api-sample-task-fail") {
                    throw IllegalStateException("INTENTIONAL API sample task failure")
                }
                sender.sendMessage("API-SAMPLE task failure scheduled")
            }

            else -> sender.sendMessage(
                "API-SAMPLE engine=${context.engine.plugin.name} " +
                    "module=${context.moduleId} " +
                    "services=${context.engine.modules().healthReport().lineSequence().firstOrNull() ?: "?"}"
            )
        }
    }

    override fun exportState(): ModuleStateSnapshot {
        if (java.io.File(lazzEngine.dataDirectory, "apisample-export-fail").exists()) {
            throw IllegalStateException("INTENTIONAL API state export failure")
        }
        return ModuleStateSnapshot(1, mapOf("sample" to "ok"))
    }

    override fun restoreState(snapshot: ModuleStateSnapshot) {
        val failMarker = java.io.File(lazzEngine.dataDirectory, "apisample-restore-fail")
        if (failMarker.exists()) {
            // Delete before throwing so the rollback restore of the previous generation
            // can succeed and prove the rollback path.
            failMarker.delete()
            throw IllegalStateException("INTENTIONAL API state restore failure")
        }
        context.logger.info("API sample restore ${snapshot.id} ${snapshot.data}")
    }
}

data class SampleProfile(val points: Int)
