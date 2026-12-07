package net.lazz.core.services.user.loader

import net.lazz.core.services.task.TaskService
import net.lazz.core.services.task.monitor.TaskRuntimeType
import net.lazz.core.services.user.User
import net.lazz.core.services.user.UserService
import org.bukkit.Sound
import org.bukkit.entity.Player
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeoutException

class UserLoader(
    private val userService: UserService,
    private val taskService: TaskService
) {

    private val loadingPlayers = ConcurrentHashMap<UUID, PlayerLoadingSession>()

    /**
     * Inicia o processo visual/logico de finalizacao do carregamento do player.
     *
     * Importante:
     * - Nao usa polling async.
     * - Nao espera user.loaded, porque isso ja foi marcado no pre-login.
     * - Faz a finalizacao em ticks sincronos curtos, garantindo seguranca com API Bukkit.
     */
    fun load(player: Player, user: User): CompletableFuture<Void> {
        val uuid = player.uniqueId
        val future = CompletableFuture<Void>()

        forceCleanup(uuid)

        val session = PlayerLoadingSession.create(userService.plugin, player)
        loadingPlayers[uuid] = session

        val taskName = taskName(uuid)
        var ticks = 0
        val maxTicks = 20

        taskService.runTimerSync(taskName, 1L, 1L, profile = false) {
            userService.logger.debug("task topo: $taskName | Loading user $uuid")
            val currentSession = loadingPlayers[uuid]
            if (currentSession !== session) {
                userService.logger.debug("task STOP SESSION: $taskName | Loading user $uuid")
                stopLoading(uuid, taskName, session)
                future.cancel(false)
                return@runTimerSync
            }

            if (!player.isOnline) {
                userService.logger.debug("task QUIT: $taskName | Loading user $uuid")
                stopLoading(uuid, taskName, session)
                future.cancel(false)
                return@runTimerSync
            }

            ticks++

            try {
                if (ticks < 2) {
                    userService.logger.debug("task TRY RETURN: $taskName | Loading user $uuid")
                    return@runTimerSync
                }

                userService.logger.debug("task LOAD 1: $taskName | Loading user $uuid")
                val loadedUser = userService.get(uuid)
                if (loadedUser == null || !loadedUser.loaded) {
                    userService.logger.debug("task LOAD 2: $taskName | Loading user $uuid")
                    if (ticks >= maxTicks) {
                        userService.logger.debug("task LOAD 3: $taskName | Loading user $uuid")
                        stopLoading(uuid, taskName, session)
                        future.completeExceptionally(TimeoutException("User $uuid was not ready before the join load timeout."))
                    }
                    return@runTimerSync
                }

                userService.logger.debug("task APPLY: $taskName | Loading user $uuid")

                if (player.isOnline) {
                    player.playSound(
                        player.location,
                        Sound.ENTITY_PLAYER_LEVELUP,
                        0.5f,
                        1.5f
                    )
                }

                userService.logger.debug("task STOP: $taskName | Loading user $uuid")
                stopLoading(uuid, taskName, session)
                taskService.recordTaskFinished(taskName, TaskRuntimeType.SYNC)
                future.complete(null)

            } catch (ex: Exception) {
                userService.logger.error("[UserLoader] Error finishing load for ${player.name}: ${ex.message}")
                ex.printStackTrace()

                stopLoading(uuid, taskName, session)
                future.completeExceptionally(ex)
            }
        }

        return future
    }

    /**
     * Centraliza a parada da task e limpeza da sessao.
     */
    private fun stopLoading(
        uuid: UUID,
        taskName: String? = null,
        session: PlayerLoadingSession? = null
    ) {
        if (session != null) {
            userService.logger.debug("task STOP REMOVE: $taskName | Loading user $uuid")
            loadingPlayers.remove(uuid, session)
            session.finish()
        } else {
            userService.logger.debug("task STOP REMOVE (session null): $taskName | Loading user $uuid")
            loadingPlayers.remove(uuid)?.finish()
        }

        userService.logger.debug("tasks canceladas: $taskName | Loading user $uuid")
        taskName?.let(taskService::cancel)
        taskName?.let(taskService::clearProfilerEntry)
    }

    private fun taskName(uuid: UUID): String = "user-load-$uuid"

    /**
     * Limpa qualquer sessao/tarefa pendente do player.
     * Pode ser chamado no quit, kick, relog ou antes de iniciar novo load.
     */
    fun forceCleanup(uuid: UUID) {
        stopLoading(uuid, taskName(uuid))
    }

    fun isLoading(uuid: UUID): Boolean {
        return loadingPlayers.containsKey(uuid)
    }
}
