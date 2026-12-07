package net.lazz.core.services.task

import net.lazz.core.Core
import net.lazz.core.annotation.OnDisable
import net.lazz.core.annotation.OnEnable
import net.lazz.core.annotation.Service
import net.lazz.core.services.log.ServiceLogger
import net.lazz.core.services.task.system.TaskSystems
import net.lazz.core.services.task.monitor.TaskLifecycleEvent
import net.lazz.core.services.task.monitor.TaskLifecycleState
import net.lazz.core.services.task.monitor.TaskRuntimeType
import net.lazz.core.services.task.enum.TaskState
import net.lazz.core.services.task.manager.AsyncTaskManager
import net.lazz.core.services.task.manager.SyncTaskManager
import net.lazz.core.services.task.monitor.TaskProfiler
import org.bukkit.Bukkit
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration

@Service
class TaskService(val plugin: Core) : net.lazz.api.service.TaskServiceApi {

    /**
     * ⚠ REGRA DE OURO:
     *
     * SYNC  → Bukkit API (player, mundo)
     * ASYNC → lógica pesada (DB, cálculo, IO)
     *
     * Nunca misture os dois diretamente.
     */

    private lateinit var profiler: TaskProfiler
    private lateinit var sync: SyncTaskManager
    private lateinit var async: AsyncTaskManager
    private lateinit var taskSystems: TaskSystems
    private val lifecycleEvents = ConcurrentHashMap<String, TaskLifecycleEvent>()
    private val lifecycleTerminalTtlMs = 30_000L

    // ================= DEBUG / STATE =================

    val logger = ServiceLogger(plugin.logService, "TaskService")

    // ================= LIFECYCLE =================


    @OnEnable
    fun onEnable() {
        profiler = TaskProfiler()
        sync = SyncTaskManager(this, profiler)
        async = AsyncTaskManager(this, profiler)
        taskSystems = TaskSystems(this)
        taskSystems.start()
        logger.info("TaskService started")
    }

    @OnDisable
    fun onDisable() {
        shutdown()
        logger.info("TaskService turned off")
    }

    fun getAllTasks(): List<String> {
        val asyncTasks = async.getTaskNames()
        val syncTasks = sync.getTaskNames()
        val systemTasks = if (::taskSystems.isInitialized) taskSystems.getRegisteredNames() else emptyList()

        return (asyncTasks + syncTasks + systemTasks).distinct()
    }

    fun getSyncTasks(): List<String> {
        return sync.getTaskNames().distinct()
    }

    fun getAsyncTasks(): List<String> {
        return async.getTaskNames().distinct()
    }

    fun getTaskSystems(): List<String> {
        return if (::taskSystems.isInitialized) taskSystems.getRegisteredNames() else emptyList()
    }

    /**
     * Retorna o TPS atual do servidor.
     *
     * ✔ Usa reflexão para compatibilidade com Paper/Spigot
     * ✔ Retorna o TPS dos últimos 1 minuto (tps[0])
     *
     * ⚠ Em servidores que não suportam getTPS(), retorna 20.0 como fallback
     *
     * @return TPS atual (Double)
     */
    fun getTPS(): Double {
        return try {
            val server = Bukkit.getServer()
            val method = server.javaClass.getMethod("getTPS")
            val tps = method.invoke(server) as DoubleArray
            tps[0]
        } catch (_: Exception) {
            20.0
        }
    }

    fun getColoredTPS(): String {
        val tps = getTPS()
        val color = when {
            tps >= 19 -> "§a"
            tps >= 17 -> "§e"
            tps >= 15 -> "§6"
            else -> "§c"
        }
        return "$color${"%.2f".format(tps)}"
    }

    /**
     * Retorna a quantidade de tasks async registradas no sistema.
     *
     * ✔ Representa tasks ativas/pendentes no AsyncTaskManager
     * ✔ Útil para debug e monitoramento
     *
     * @return quantidade de tasks
     */
    fun getQueueSize(): Int {
        return async.getQueueSize()
    }

    /**
     * Retorna a quantidade de threads atualmente em uso no executor async.
     *
     * ✔ Baseado no ThreadPoolExecutor
     * ✔ Mostra threads que estão executando tasks no momento
     *
     * @return número de threads ativas
     */
    fun getActiveThreads(): Int {
        return async.getActiveThreads()
    }

    /**
     * Retorna o estado geral do servidor baseado no TPS.
     *
     * ✔ Classificação simples para UI/Admin:
     * - ESTÁVEL   (>= 19 TPS)
     * - MODERADO  (>= 17 TPS)
     * - SOB CARGA (>= 15 TPS)
     * - CRÍTICO   (< 15 TPS)
     *
     * ✔ Usado em menus/admin/debug
     *
     * @return string formatada com cor do Minecraft
     */
    fun getState(): TaskState {
        val tps = getTPS()

        return when {
            tps >= 19 -> TaskState.STABLE
            tps >= 17 -> TaskState.MODERATE
            tps >= 15 -> TaskState.UNDER_LOAD
            else -> TaskState.CRITICAL
        }
    }

    /**
     * Retorna as tasks mais pesadas (top lag) registradas pelo profiler.
     *
     * ✔ Ordena por maior tempo de execução (max)
     * ✔ Retorna as principais tasks que causam impacto
     *
     * ✔ Formato:
     * "#1 task-name | avg=5ms | max=40ms"
     *
     * ✔ Usado em:
     * - Menu admin
     * - Debug
     * - Diagnóstico de lag
     *
     * @return lista formatada das top tasks
     */
    fun getTopTasks(): List<String> {
        return dumpTop()
    }

    fun clearProfilerEntry(name: String) {
        profiler.remove(name)
    }

    fun getLifecycleEvents(): List<TaskLifecycleEvent> {
        purgeLifecycleHistory()
        return lifecycleEvents.values
            .sortedWith(
                compareByDescending<TaskLifecycleEvent> { it.timestampMillis }
                    .thenBy { it.name }
            )
            .toList()
    }

    fun recordTaskActive(name: String, runtime: TaskRuntimeType) {
        pushLifecycle(TaskLifecycleEvent(name = name, state = TaskLifecycleState.ACTIVE, runtime = runtime))
    }

    fun recordTaskFinished(name: String, runtime: TaskRuntimeType, durationMs: Long? = null) {
        pushLifecycle(
            TaskLifecycleEvent(
                name = name,
                state = TaskLifecycleState.FINISHED,
                runtime = runtime,
                durationMs = durationMs
            )
        )
    }

    fun recordTaskCancelled(name: String, runtime: TaskRuntimeType, reason: String? = null) {
        pushLifecycle(
            TaskLifecycleEvent(
                name = name,
                state = TaskLifecycleState.CANCELLED,
                runtime = runtime,
                reason = reason
            )
        )
    }

    fun recordTaskFailed(name: String, runtime: TaskRuntimeType, durationMs: Long? = null, reason: String) {
        pushLifecycle(
            TaskLifecycleEvent(
                name = name,
                state = TaskLifecycleState.FAILED,
                runtime = runtime,
                durationMs = durationMs,
                reason = reason
            )
        )
    }

    fun describeThrowable(error: Throwable): String {
        val message = error.message?.trim().orEmpty()
        return if (message.isNotBlank()) {
            "${error.javaClass.simpleName}: $message"
        } else {
            error.javaClass.simpleName
        }
    }

    private fun requireTaskSystems(): TaskSystems {
        check(::taskSystems.isInitialized) { "TaskSystems is not initialized yet" }
        return taskSystems
    }

    // ========================= SYNC =========================

    /**
     * Executa uma task na thread principal do servidor (Bukkit).
     *
     * ✔ Usar para:
     * - Player (mensagens, teleport, inventário)
     * - Mundo (blocos, entidades)
     *
     * ⚠ Nunca colocar operações pesadas aqui (DB, HTTP, loops grandes)
     *
     * @param name Nome único da task (usado para controle/cancelamento)
     *
     * EXEMPLO:
     * taskManager.runSync("teleport-player") {
     *     player.teleport(spawnLocation)
     *     player.sendMessage("§aVocê foi teleportado!")
     * }
     */
    override fun runSync(name: String, profile: Boolean, task: () -> Unit) =
        sync.run(name, profile, task)

    fun runSync(name: String, task: () -> Unit) = runSync(name, true, task)

    /**
     * Executa uma task na thread principal após um delay (em ticks).
     *
     * ✔ 20 ticks = 1 segundo
     *
     * ✔ Usar para:
     * - Ações atrasadas (ex: abrir menu depois de X ticks)
     *
     * @param delayTicks Tempo de espera em ticks
     *
     * EXEMPLO:
     * taskManager.runSyncLater("open-menu", 40) { // 2 segundos
     *     player.openInventory(menu)
     * }
     */
    override fun runSyncLater(name: String, delayTicks: Long, profile: Boolean, task: () -> Unit) =
        sync.runLater(name, delayTicks, profile, task)

    fun runSyncLater(name: String, delayTicks: Long, task: () -> Unit) =
        runSyncLater(name, delayTicks, true, task)

    /**
     * Executa uma task repetidamente na thread principal.
     *
     * ✔ Usar para:
     * - Atualizações visuais
     * - Scoreboard
     * - Animações
     *
     * ⚠ Cuidado: roda na main thread → pode causar lag
     *
     * @param delayTicks Delay inicial
     * @param periodTicks Intervalo entre execuções
     *
     * EXEMPLO:
     * taskManager.runTimerSync("scoreboard-update", 0, 20) {
     *     updateScoreboard(player)
     * }
     */
    override fun runTimerSync(name: String, delayTicks: Long, periodTicks: Long, profile: Boolean, task: () -> Unit) =
        sync.runTimer(name, delayTicks, periodTicks, profile, task)

    fun runTimerSync(name: String, delayTicks: Long, periodTicks: Long, task: () -> Unit) =
        runTimerSync(name, delayTicks, periodTicks, true, task)


    // ========================= ASYNC =========================

    /**
     * Executa uma task em thread separada (assíncrona).
     *
     * ✔ Usar para:
     * - Banco de dados
     * - HTTP/API
     * - Cálculos pesados
     *
     * ⚠ NÃO usar Bukkit API aqui
     *
     * @param name Nome único da task
     *
     * EXEMPLO:
     * taskManager.runAsync("load-user-data") {
     *     val data = userRepository.findById(player.uniqueId)
     *
     *     // volta pra main thread pra aplicar
     *     taskManager.runAsync("apply-user-data") {
     *         player.sendMessage("§aSeus dados foram carregados!")
     *         applyData(player, data)
     *     }
     * }
     */
    override fun runAsync(name: String, profile: Boolean, task: () -> Unit) =
        async.run(name, profile, task)

    fun runAsync(name: String, task: () -> Unit) = runAsync(name, true, task)

    /**
     * Executa uma task async após um delay.
     *
     * ✔ Ideal para:
     * - Retry de conexão
     * - Espera não bloqueante
     *
     * @param delay Tempo de espera (Duration)
     *
     * EXEMPLO:
     * taskManager.runAsyncLater("retry-db", Duration.ofSeconds(5)) {
     *     reconnectDatabase()
     * }
     */
    override fun runAsyncLater(name: String, delay: Duration, profile: Boolean, task: () -> Unit) =
        async.runLater(name, delay.inWholeMilliseconds, profile, task)

    fun runAsyncLater(name: String, delay: Duration, task: () -> Unit) =
        runAsyncLater(name, delay, true, task)

    /**
     * Executa uma task async repetidamente.
     *
     * ✔ Usar para:
     * - Monitoramento (DB, conexão)
     * - Sistemas de background
     *
     * ⚠ Evitar intervalos muito curtos (<50ms)
     *
     * @param interval Intervalo entre execuções
     *
     * EXEMPLO:
     * taskManager.runTimerAsync("database-healthcheck", Duration.ofSeconds(10)) {
     *     checkDatabaseConnection()
     * }
     */
    override fun runTimerAsync(name: String, interval: Duration, profile: Boolean, task: () -> Unit) =
        async.runTimer(name, interval.inWholeMilliseconds, interval.inWholeMilliseconds, profile, task)

    fun runTimerAsync(name: String, interval: Duration, task: () -> Unit) =
        runTimerAsync(name, interval, true, task)


    // ========================= CONTROL =========================

    /**
     * Cancela uma task pelo nome.
     *
     * ✔ Cancela tanto sync quanto async
     * ✔ Seguro mesmo se não existir
     *
     * @param name Nome da task
     *
     * EXEMPLO:
     * taskManager.cancel("scoreboard-update")
     */
    override fun cancel(name: String) {
        sync.cancel(name)
        async.cancel(name)
        if (::taskSystems.isInitialized) {
            taskSystems.cancel(name)
        }
    }

    /**
     * Cancela TODAS as tasks registradas.
     *
     * ✔ Usar em:
     * - shutdown do plugin
     * - reload
     *
     * EXEMPLO:
     * override fun onDisable() {
     *     taskManager.cancelAll()
     * }
     */
    fun cancelAll() {
        sync.cancelAll()
        async.cancelAll()
        if (::taskSystems.isInitialized) {
            taskSystems.clear()
        }
    }

    fun shutdown() {
        if (::taskSystems.isInitialized) {
            taskSystems.shutdown()
        }

        sync.cancelAll()
        async.shutdown()
    }

    fun taskSystem(name: String, intervalSeconds: Long, task: () -> Unit) =
        requireTaskSystems().register(name, intervalSeconds, task)

    fun taskSystem(name: String, intervalSeconds: Long, initialDelaySeconds: Long, task: () -> Unit) =
        requireTaskSystems().register(name, intervalSeconds, initialDelaySeconds, task)

    fun cancelTaskSystem(name: String): Boolean {
        return if (::taskSystems.isInitialized) taskSystems.cancel(name) else false
    }

    // ================= DEBUG =================

    fun dumpTop(): List<String> {
        return profiler.snapshot()
            .map { (name, stat) ->
                val avg = stat.totalTime.get() / (stat.executions.get().coerceAtLeast(1))
                val max = stat.maxTime.get()

                Triple(name, avg / 1_000_000, max / 1_000_000)
            }
            .filter { (_, avg, max) -> avg > 0 || max > 0 }
            .sortedByDescending { it.third }
            .take(10)
            .mapIndexed { i, (name, avg, max) ->
                "#${i + 1} $name | avg=${avg}ms | max=${max}ms"
            }
    }

    private fun pushLifecycle(event: TaskLifecycleEvent) {
        lifecycleEvents[event.name] = event
        purgeLifecycleHistory()
    }

    private fun purgeLifecycleHistory() {
        val now = System.currentTimeMillis()

        lifecycleEvents.entries.removeIf { (_, event) ->
            event.state != TaskLifecycleState.ACTIVE &&
                (now - event.timestampMillis) > lifecycleTerminalTtlMs
        }
    }
}
