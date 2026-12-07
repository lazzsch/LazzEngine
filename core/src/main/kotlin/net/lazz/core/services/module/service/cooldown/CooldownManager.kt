package net.lazz.core.services.module.service.cooldown

import net.lazz.core.services.module.ModuleService
import net.lazz.core.services.task.TaskService
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.minutes

class CooldownManager(
    moduleService: ModuleService,
    private val taskService: TaskService
) {

    private val logger = moduleService.logger

    private val cooldowns = ConcurrentHashMap<String, ConcurrentHashMap<UUID, Long>>()

    @Volatile
    private var started = false

    private val taskName = "cooldown-cleanup"

    // ================= START =================

    fun start() {

        if (started) return
        started = true

        taskService.runTimerAsync(taskName, 1.minutes) {

            try {
                val now = System.currentTimeMillis()

                cooldowns.entries.removeIf { (_, map) ->
                    map.entries.removeIf { (_, last) -> now - last > 600_000 }
                    map.isEmpty()
                }

            } catch (ex: Exception) {
                logger.error("Cooldown cleanup error: ${ex.message}")
            }
        }

        logger.debug("Cooldown cleanup task started (TimerAsync)")
    }

    fun stop() { taskService.cancel(taskName) }

    // ================= API =================

    fun buildKey(command: String, sub: String?): String {
        return if (!sub.isNullOrBlank()) "$command:${sub.lowercase()}" else command
    }

    fun getRemaining(key: String, uuid: UUID, cooldown: Long): Long {

        val now = System.currentTimeMillis()

        val map = cooldowns[key] ?: return 0
        val last = map[uuid] ?: return 0

        val remaining = (last + cooldown) - now

        return if (remaining > 0) remaining else 0
    }

    fun hasCooldown(key: String, uuid: UUID, cooldown: Long): Boolean {
        return getRemaining(key, uuid, cooldown) > 0
    }

    fun apply(key: String, uuid: UUID) {
        cooldowns
            .computeIfAbsent(key) { ConcurrentHashMap() }[uuid] =
            System.currentTimeMillis()
    }

    fun clearPlayer(uuid: UUID) {
        cooldowns.forEach { (_, map) ->
            map.remove(uuid)
        }
    }

    fun clearCommand(command: String) {
        val normalized = command.lowercase()
        cooldowns.keys
            .filter { it == normalized || it.startsWith("$normalized:") }
            .forEach { cooldowns.remove(it) }
    }

    fun clearAll() {
        cooldowns.clear()
    }
}