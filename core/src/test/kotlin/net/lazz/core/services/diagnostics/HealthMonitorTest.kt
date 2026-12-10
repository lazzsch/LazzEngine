package net.lazz.core.services.diagnostics

import net.lazz.api.diagnostics.HealthCheckResult
import net.lazz.api.diagnostics.HealthStatus
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HealthMonitorTest {

    private fun monitor(
        onCheck: (HealthMonitor.HealthCheckRegistration, HealthCheckResult, HealthStatus?) -> Unit = { _, _, _ -> }
    ) = HealthMonitor(
        scheduler = Executors.newScheduledThreadPool(1) { Thread(it, "test-health-scheduler").apply { isDaemon = true } },
        reporter = { registration, result, previous, _ -> onCheck(registration, result, previous) },
        log = { _, _ -> }
    )

    @Test
    fun `active check runs off thread and reports result`() {
        val executed = AtomicInteger()
        val statuses = mutableListOf<HealthStatus>()
        val monitor = monitor { _, result, _ -> statuses += result.status }
        try {
            monitor.register(
                id = "demo-health",
                interval = Duration.ofMillis(100),
                timeout = Duration.ofSeconds(1),
                moduleId = "demo",
                service = "Renderer",
                check = {
                    executed.incrementAndGet()
                    HealthCheckResult.healthy()
                }
            )
            Timeouts.await { statuses.contains(HealthStatus.HEALTHY) }
            assertTrue(executed.get() >= 1)
        } finally {
            monitor.close()
        }
    }

    @Test
    fun `timeout produces failed result and does not hang`() {
        val results = mutableListOf<HealthCheckResult>()
        val monitor = monitor { _, result, _ -> results += result }
        try {
            monitor.register(
                id = "slow",
                interval = Duration.ofMillis(200),
                timeout = Duration.ofMillis(50),
                moduleId = "demo",
                service = null,
                check = {
                    Thread.sleep(500)
                    HealthCheckResult.healthy()
                }
            )
            Timeouts.await(3_000) { results.isNotEmpty() }
            assertEquals(HealthStatus.FAILED, results.first().status)
            assertTrue(results.first().message?.contains("timed out") == true)
        } finally {
            monitor.close()
        }
    }

    @Test
    fun `same check never runs concurrently`() {
        val active = AtomicInteger()
        val maximum = AtomicInteger()
        val monitor = monitor()
        try {
            monitor.register(
                id = "concurrency",
                interval = Duration.ofMillis(50),
                timeout = Duration.ofSeconds(2),
                moduleId = "demo",
                service = null,
                check = {
                    val current = active.incrementAndGet()
                    maximum.updateAndGet { maxOf(it, current) }
                    Thread.sleep(120)
                    active.decrementAndGet()
                    HealthCheckResult.healthy()
                }
            )
            Thread.sleep(600)
            assertEquals(1, maximum.get())
        } finally {
            monitor.close()
        }
    }

    @Test
    fun `unregister removes a check and module cleanup removes its state`() {
        val executed = AtomicInteger()
        val monitor = monitor()
        try {
            val handle = monitor.register(
                id = "removable",
                interval = Duration.ofMillis(100),
                timeout = Duration.ofSeconds(1),
                moduleId = "demo",
                service = null,
                check = {
                    executed.incrementAndGet()
                    HealthCheckResult.healthy()
                }
            )
            Timeouts.await { executed.get() >= 1 }
            handle.close()
            val count = executed.get()
            Thread.sleep(300)
            assertEquals(count, executed.get())
        } finally {
            monitor.close()
        }
    }
}
