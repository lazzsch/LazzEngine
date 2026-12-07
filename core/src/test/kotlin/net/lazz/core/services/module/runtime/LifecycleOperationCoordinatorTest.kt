package net.lazz.core.services.module.runtime

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class LifecycleOperationCoordinatorTest {
    @Test
    fun `callback initiated lifecycle mutation is rejected without blocking`() {
        val coordinator = LifecycleOperationCoordinator()
        coordinator.run("reload", false) {
            coordinator.asCallback {
                assertFailsWith<IllegalStateException> {
                    coordinator.run("disable", true) { Unit }
                }
            }
        }
    }

    @Test
    fun `conflicting lifecycle operation waits without holding monitor`() {
        val coordinator = LifecycleOperationCoordinator()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val done = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        pool.submit {
            coordinator.run("first", false) { entered.countDown(); release.await() }
        }
        assertTrue(entered.await(1, TimeUnit.SECONDS))
        pool.submit { coordinator.run("second", false) { done.countDown() } }
        assertTrue(!done.await(50, TimeUnit.MILLISECONDS))
        release.countDown()
        assertTrue(done.await(1, TimeUnit.SECONDS))
        pool.shutdownNow()
    }
}
