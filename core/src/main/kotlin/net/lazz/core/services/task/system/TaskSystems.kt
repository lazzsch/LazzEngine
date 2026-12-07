package net.lazz.core.services.task.system

import net.lazz.core.services.log.ServiceLogger
import net.lazz.core.services.task.TaskService
import net.lazz.core.services.task.monitor.TaskRuntimeType
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.seconds

class TaskSystems(
    // Serviço principal de tasks, usado para agendar, cancelar e monitorar tarefas
    private val taskService: TaskService
) {

    companion object {
        // Nome fixo da task interna que funciona como "dispatcher"
        // Essa task roda em loop de tempo em tempo e verifica quais sistemas precisam executar
        private const val DISPATCHER_TASK = "__tasksystems_dispatcher__"
    }

    // Logger específico dessa classe
    private val logger = ServiceLogger(taskService.plugin.logService, "TaskSystems")

    // Armazena todos os sistemas registrados pelo nome
    // Exemplo: cleanup_cache, save_users, update_stats
    private val systems = ConcurrentHashMap<String, ScheduledSystem>()

    // Evita que o dispatch rode ao mesmo tempo em concorrência
    // Se uma execução ainda estiver ativa, a próxima é ignorada
    private val running = AtomicBoolean(false)

    // Sequência usada para manter ordem de registro
    // Isso ajuda quando duas tasks têm o mesmo nextRunAtMs
    private val sequence = AtomicLong(0L)

    fun start() {
        // Garante que não exista um dispatcher anterior rodando duplicado
        taskService.cancel(DISPATCHER_TASK)

        // Inicia uma task assíncrona repetitiva que roda a cada 1 segundo
        // Ela chama o método dispatch(), que verifica quais sistemas precisam executar
        taskService.runTimerAsync(DISPATCHER_TASK, 1.seconds, profile = false) {
            dispatch()
        }

        logger.info("TaskSystems started")
    }

    fun register(name: String, intervalSeconds: Long, task: () -> Unit): TaskSystemHandle {
        // Registro simples: initialDelay = interval
        // Ou seja, a primeira execução acontece após o intervalo definido
        return register(name, intervalSeconds, intervalSeconds, task)
    }

    fun register(
        name: String,
        intervalSeconds: Long,
        initialDelaySeconds: Long,
        task: () -> Unit
    ): TaskSystemHandle {
        // Normaliza e valida o nome
        val normalizedName = normalizeName(name)

        // Impede intervalos inválidos
        require(intervalSeconds > 0) { "intervalSeconds must be greater than zero" }
        require(initialDelaySeconds >= 0) { "initialDelaySeconds must be greater than or equal to zero" }

        // Se já existir um sistema com o mesmo nome, cancela antes de recriar
        cancel(normalizedName)

        // Cria a estrutura interna do sistema agendado
        val system = ScheduledSystem(
            name = normalizedName,

            // Intervalo convertido para milissegundos
            intervalMs = intervalSeconds * 1000L,

            // Momento exato em que ele deverá executar pela primeira vez
            nextRunAtMs = System.currentTimeMillis() + (initialDelaySeconds * 1000L),

            // Ordem de criação
            order = sequence.incrementAndGet(),

            // A ação que será executada
            action = task
        )

        // Salva no mapa principal
        systems[normalizedName] = system

        // Registra essa task no monitoramento interno como ASYNC
        taskService.recordTaskActive(normalizedName, TaskRuntimeType.ASYNC)

        logger.debug("Registered task system '$normalizedName' every ${intervalSeconds}s")

        // Retorna um handle para facilitar cancelamento/checagem depois
        return TaskSystemHandle(this, normalizedName)
    }

    fun taskSystem(name: String, intervalSeconds: Long, task: () -> Unit): TaskSystemHandle {
        // Alias para register(...)
        return register(name, intervalSeconds, task)
    }

    fun taskSystem(
        name: String,
        intervalSeconds: Long,
        initialDelaySeconds: Long,
        task: () -> Unit
    ): TaskSystemHandle {
        // Alias para register(...)
        return register(name, intervalSeconds, initialDelaySeconds, task)
    }

    fun cancel(name: String): Boolean {
        val normalizedName = normalizeName(name)

        // Remove o sistema do mapa
        val removed = systems.remove(normalizedName)?.also {
            // Marca internamente como cancelado
            it.cancelled = true
        } != null

        if (removed) {
            // Informa ao sistema de monitoramento que a task foi cancelada
            taskService.recordTaskCancelled(normalizedName, TaskRuntimeType.ASYNC, "manual_cancel")
            logger.debug("Cancelled task system '$normalizedName'")
        }

        return removed
    }

    fun clear() {
        // Cancela todos os sistemas registrados
        systems.keys.toList().forEach { cancel(it) }
    }

    fun shutdown() {
        // Para o dispatcher
        taskService.cancel(DISPATCHER_TASK)

        // Cancela todos os sistemas
        clear()

        logger.info("TaskSystems stopped")
    }

    fun has(name: String): Boolean {
        // Verifica se existe um sistema com esse nome
        return systems.containsKey(normalizeName(name))
    }

    fun size(): Int {
        // Quantidade de sistemas registrados
        return systems.size
    }

    fun getRegisteredNames(): List<String> {
        // Retorna os nomes em ordem alfabética
        return systems.keys.sorted()
    }

    fun dump(): List<String> {
        val now = System.currentTimeMillis()

        return systems.values
            // Ordena pelo próximo tempo de execução, e em empate pela ordem de criação
            .sortedWith(compareBy<ScheduledSystem> { it.nextRunAtMs }.thenBy { it.order })
            .map { system ->
                // Calcula em quantos segundos a task vai rodar novamente
                val nextInSeconds = (system.nextRunAtMs - now).coerceAtLeast(0L) / 1000.0

                // Retorna uma string amigável para debug/diagnóstico
                "${system.name} | every ${system.intervalMs / 1000}s | next in ${
                    String.format(Locale.US, "%.1f", nextInSeconds)
                }s"
            }
    }

    private fun dispatch() {
        // Impede duas execuções simultâneas do dispatcher
        // Se já estiver rodando, sai imediatamente
        if (!running.compareAndSet(false, true)) return

        try {
            val now = System.currentTimeMillis()

            // Busca todos os sistemas que já passaram do tempo de execução
            val due = systems.values
                .asSequence()
                .filter { it.isDue(now) }
                .sortedWith(compareBy<ScheduledSystem> { it.nextRunAtMs }.thenBy { it.order })
                .toList()

            // Se nada estiver pronto para rodar, sai
            if (due.isEmpty()) return

            // Fila local para processar os sistemas devidos
            val queue = ArrayDeque(due)

            while (queue.isNotEmpty()) {
                val system = queue.removeFirst()

                // Garante que o sistema ainda é o atual no mapa e não foi cancelado
                if (!isCurrent(system)) continue

                // Executa a action do sistema
                runSystem(system)

                // Se ainda continuar válido após rodar,
                // agenda a próxima execução somando o intervalo ao tempo atual
                if (isCurrent(system)) {
                    system.nextRunAtMs = System.currentTimeMillis() + system.intervalMs
                }
            }
        } catch (ex: Exception) {
            logger.error("Dispatcher error: ${taskService.describeThrowable(ex)}")
            ex.printStackTrace()
        } finally {
            // Libera o dispatcher para a próxima rodada
            running.set(false)
        }
    }

    private fun runSystem(system: ScheduledSystem) {
        val start = System.nanoTime()

        try {
            // Executa o código da task registrada
            system.action()
        } catch (ex: Exception) {
            // Se a task falhar, loga o erro
            logger.error("Task system '${system.name}' failed: ${taskService.describeThrowable(ex)}")
            ex.printStackTrace()
        } finally {
            val durationMs = (System.nanoTime() - start) / 1_000_000

            // Se a execução demorar 50ms ou mais, loga debug
            // útil para detectar tasks pesadas
            if (durationMs >= 50) {
                logger.debug("Task system '${system.name}' executed in ${durationMs}ms")
            }
        }
    }

    private fun isCurrent(system: ScheduledSystem): Boolean {
        // Verifica se:
        // 1. não foi cancelado
        // 2. ainda é exatamente a mesma instância armazenada no mapa
        // Isso evita rodar sistemas substituídos por outro register com mesmo nome
        return !system.cancelled && systems[system.name] === system
    }

    private fun normalizeName(name: String): String {
        // Remove espaços extras e valida se não ficou vazio
        val normalized = name.trim()
        require(normalized.isNotBlank()) { "Task system name cannot be blank" }
        return normalized
    }

    private data class ScheduledSystem(
        // Nome único do sistema
        val name: String,

        // Intervalo entre execuções em milissegundos
        val intervalMs: Long,

        // Próximo momento em que ele deve rodar
        @Volatile var nextRunAtMs: Long,

        // Ordem de criação, usada como critério de desempate
        val order: Long,

        // Código que será executado
        val action: () -> Unit
    ) {
        // Marca se foi cancelado
        @Volatile
        var cancelled: Boolean = false

        fun isDue(now: Long): Boolean {
            // Está pronto para rodar se:
            // - não foi cancelado
            // - o horário atual já passou do nextRunAtMs
            return !cancelled && now >= nextRunAtMs
        }
    }

    class TaskSystemHandle internal constructor(
        // Referência ao owner para poder cancelar depois
        private val owner: TaskSystems,

        // Nome do sistema registrado
        val name: String
    ) {
        // Cancela esse sistema
        fun cancel(): Boolean = owner.cancel(name)

        // Verifica se ainda está ativo
        fun isActive(): Boolean = owner.has(name)
    }
}