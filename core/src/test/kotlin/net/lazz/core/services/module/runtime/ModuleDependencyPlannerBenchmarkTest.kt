package net.lazz.core.services.module.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Micro-benchmark of the pure dependency planner. It is a real measurement of the
 * planner in this JVM, not a server benchmark. MSPT/TPS numbers must be measured on a
 * real Paper server and are not fabricated here.
 */
class ModuleDependencyPlannerBenchmarkTest {

    private fun graph(size: Int): ModuleDependencyGraph {
        val graph = ModuleDependencyGraph()
        graph.update(ModuleGraphNode("m0", "1.0.0"))

        for (i in 1 until size) {
            val dependencies = buildList {
                add(DependencyRequirement("m${i - 1}"))
                if (i > 10) add(DependencyRequirement("m${i - 10}", VersionConstraint.ANY, false))
            }
            graph.update(ModuleGraphNode("m$i", "1.0.0", dependencies))
        }
        return graph
    }

    private fun measure(label: String, iterations: Int, block: () -> Unit) {
        // Warm up.
        repeat(3) { block() }

        val start = System.nanoTime()
        repeat(iterations) { block() }
        val elapsedMs = (System.nanoTime() - start) / 1_000_000.0

        println(
            "BENCH $label: ${"%.3f".format(elapsedMs)}ms total, " +
                "${"%.4f".format(elapsedMs / iterations)}ms/op ($iterations iterations)"
        )
    }

    @Test
    fun `planner scales for 10 50 and 100 modules`() {
        listOf(10, 50, 100, 300).forEach { size ->
            val graph = graph(size)
            val active = graph.all().map { it.normalizedId }.toSet()

            measure("topological-$size", 20) {
                val order = graph.topologicalOrder()
                assertEquals(size, order.size)
            }

            measure("reload-plan-$size", 10) {
                val plan = graph.planReload("m0", ReloadStrategy.SAFE, active)
                assertTrue(plan.canProceed)
                assertEquals(size, plan.affected.size)
            }

            measure("validation-$size", 20) {
                assertTrue(graph.validate(active).isValid)
            }
        }
    }
}
