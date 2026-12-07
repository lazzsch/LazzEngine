package net.lazz.core.services.module.runtime

import java.util.concurrent.CountDownLatch
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModuleServiceRegistryTest {

    interface PingService {
        fun ping(): String
    }

    class PingImpl : PingService {
        override fun ping(): String = "pong"
    }

    private interface HiddenService {
        fun hidden()
    }

    @Test
    fun `non-public contracts are rejected`() {
        val registry = ModuleServiceRegistry()

        assertFailsWith<IllegalArgumentException> {
            registry.register(HiddenService::class, object : HiddenService {
                override fun hidden() = Unit
            }, "provider", "1.0.0", 1)
        }
    }

    @Test
    fun `typed service round trip and owner removal`() {
        val registry = ModuleServiceRegistry()
        val impl = PingImpl()

        registry.register(PingService::class, impl, "provider", "1.0.0", 1)

        assertTrue(registry.require(PingService::class) === impl)
        assertEquals("pong", registry.require(PingService::class).ping())
        assertEquals(1, registry.snapshot().size)

        registry.unregisterOwner("provider")

        assertNull(registry.getOrNull(PingService::class))
        assertFailsWith<ServiceUnavailableException> {
            registry.require(PingService::class)
        }
    }

    @Test
    fun `a second owner cannot hijack an existing contract`() {
        val registry = ModuleServiceRegistry()
        registry.register(PingService::class, PingImpl(), "provider", "1.0.0", 1)

        assertFailsWith<IllegalStateException> {
            registry.register(PingService::class, PingImpl(), "other", "1.0.0", 1)
        }
    }

    @Test
    fun `consumers must be declared dependents`() {
        val registry = ModuleServiceRegistry()
        registry.register(PingService::class, PingImpl(), "provider", "1.0.0", 1)
        registry.dependencyCheck = { consumer, owner -> consumer == "consumer" && owner == "provider" }

        assertTrue(registry.require(PingService::class, "consumer") is PingImpl)
        assertNull(registry.getOrNull(PingService::class, "stranger"))
        assertFailsWith<ServiceUnavailableException> {
            registry.require(PingService::class, "stranger")
        }
    }

    @Test
    fun `quiesce waits for in-flight leases`() {
        val registry = ModuleServiceRegistry()
        registry.register(PingService::class, PingImpl(), "provider", "1.0.0", 1)

        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()

        executor.submit {
            registry.withLease(PingService::class) {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
        }

        assertTrue(entered.await(5, TimeUnit.SECONDS))

        // Quiescing must block new lookups immediately and time out while the lease is held.
        val blocked = registry.quiesce(setOf("provider"), 100)
        assertFalse(blocked.success)
        assertFailsWith<ServiceUnavailableException> {
            registry.require(PingService::class)
        }

        release.countDown()
        assertTrue(registry.quiesce(setOf("provider"), 5_000).success)

        registry.resume(setOf("provider"))
        assertEquals("pong", registry.require(PingService::class).ping())

        executor.shutdownNow()
    }

    @Test
    fun `a new generation cannot replace a contract while a lease is active`() {
        val registry = ModuleServiceRegistry()
        registry.register(PingService::class, PingImpl(), "provider", "1.0.0", 1)

        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()

        executor.submit {
            registry.withLease(PingService::class) {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
        }

        assertTrue(entered.await(5, TimeUnit.SECONDS))
        registry.unregisterOwner("provider")

        assertFailsWith<IllegalStateException> {
            registry.register(PingService::class, PingImpl(), "provider", "2.0.0", 2)
        }

        release.countDown()
        executor.shutdown()
        executor.awaitTermination(5, TimeUnit.SECONDS)
    }

    @Test
    fun `service info exposes owner version generation and state`() {
        val registry = ModuleServiceRegistry()
        registry.register(PingService::class, PingImpl(), "provider", "2.3.4", 7)

        val info = registry.snapshot().single()
        assertEquals("provider", info.owner)
        assertEquals("2.3.4", info.version)
        assertEquals(7, info.generation)
        assertEquals(ServiceState.AVAILABLE, info.state)
    }

    @Test
    fun `unload hides a service immediately but waits for an active lease`() {
        val registry = ModuleServiceRegistry()
        registry.register(PingService::class, PingImpl(), "provider", "1.0.0", 1)

        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()

        executor.submit {
            registry.withLease(PingService::class) {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
        }

        assertTrue(entered.await(5, TimeUnit.SECONDS))

        registry.unregisterOwner("provider")

        // The contract is no longer resolvable, but the lease is still tracked.
        assertFailsWith<ServiceUnavailableException> { registry.require(PingService::class) }
        assertEquals(1, registry.snapshot().sumOf { it.activeLeases })

        release.countDown()
        executor.shutdown()
        executor.awaitTermination(5, TimeUnit.SECONDS)

        // Once the lease finishes, the retired record is removed entirely.
        assertTrue(registry.snapshot().isEmpty())
    }

    @Test
    fun `async lease remains active until returned stage completes`() {
        val registry = ModuleServiceRegistry()
        registry.register(PingService::class, PingImpl(), "provider", "1.0.0", 9)
        val work = CompletableFuture<String>()

        val leased = registry.withLeaseAsync(PingService::class.java) { service ->
            assertEquals("pong", service.ping())
            work
        }

        assertEquals(1, registry.snapshot().single().activeLeases)
        val quiesce = registry.quiesce(setOf("provider"), 25)
        assertFalse(quiesce.success)
        assertFailsWith<ServiceUnavailableException> { registry.require(PingService::class) }

        work.complete("done")
        assertEquals("done", leased.toCompletableFuture().get(1, TimeUnit.SECONDS))
        assertEquals(0, registry.snapshot().single().activeLeases)
        assertTrue(registry.quiesce(setOf("provider"), 100).success)
    }

    @Test
    fun `async lease releases when operation throws before returning a stage`() {
        val registry = ModuleServiceRegistry()
        registry.register(PingService::class, PingImpl(), "provider", "1.0.0", 1)

        assertFailsWith<IllegalArgumentException> {
            registry.withLeaseAsync<PingService, String>(PingService::class.java) {
                throw IllegalArgumentException("operation failed")
            }
        }
        assertEquals(0, registry.snapshot().single().activeLeases)
    }
}
