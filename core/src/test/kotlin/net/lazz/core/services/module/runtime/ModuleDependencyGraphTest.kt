package net.lazz.core.services.module.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ModuleDependencyGraphTest {

    private fun node(
        id: String,
        version: String = "1.0.0",
        dependencies: List<DependencyRequirement> = emptyList(),
        exports: List<String> = emptyList()
    ) = ModuleGraphNode(id, version, dependencies, exports)

    @Test
    fun `topological order places required dependencies first`() {
        val graph = ModuleDependencyGraph()

        graph.update(node("lazz-arena", dependencies = listOf(DependencyRequirement("lazz-pvp"))))
        graph.update(node("lazz-pvp"))
        graph.update(node("lazz-combat", dependencies = listOf(DependencyRequirement("lazz-pvp"))))
        graph.update(node("lazz-ranking", dependencies = listOf(DependencyRequirement("lazz-combat"))))

        val order = graph.topologicalOrder()
        val index = order.associateWith { order.indexOf(it) }

        assertTrue(index.getValue("lazz-pvp") < index.getValue("lazz-combat"))
        assertTrue(index.getValue("lazz-combat") < index.getValue("lazz-ranking"))
        assertTrue(index.getValue("lazz-pvp") < index.getValue("lazz-arena"))
    }

    @Test
    fun `transitive dependency and dependent queries`() {
        val graph = ModuleDependencyGraph()
        graph.update(node("a"))
        graph.update(node("b", dependencies = listOf(DependencyRequirement("a"))))
        graph.update(node("c", dependencies = listOf(DependencyRequirement("b"))))
        graph.update(node("d", dependencies = listOf(DependencyRequirement("c"))))

        assertEquals(setOf("a", "b"), graph.dependenciesOf("c"))
        assertEquals(setOf("c", "d"), graph.transitiveDependents("b"))
        assertEquals(setOf("b"), graph.directDependents("a"))
    }

    @Test
    fun `missing required dependency blocks validation while optional does not`() {
        val graph = ModuleDependencyGraph()
        graph.update(
            node(
                "consumer",
                dependencies = listOf(
                    DependencyRequirement("required", required = true),
                    DependencyRequirement("optional", required = false)
                )
            )
        )

        val validation = graph.validate()
        assertFalse(validation.isValid)
        assertTrue(validation.blockingIssues.any { it.type == GraphIssueType.MISSING_REQUIRED_DEPENDENCY })
        assertTrue(validation.warnings.any { it.type == GraphIssueType.MISSING_OPTIONAL_DEPENDENCY })
    }

    @Test
    fun `incompatible required version blocks and optional only warns`() {
        val graph = ModuleDependencyGraph()
        graph.update(node("provider", version = "1.5.0"))
        graph.update(
            node(
                "hard",
                dependencies = listOf(
                    DependencyRequirement("provider", VersionConstraint.parse(">=2.0.0"), true)
                )
            )
        )
        graph.update(
            node(
                "soft",
                dependencies = listOf(
                    DependencyRequirement("provider", VersionConstraint.parse(">=2.0.0"), false)
                )
            )
        )

        val validation = graph.validate()
        assertFalse(validation.isValid)
        assertTrue(validation.blockingIssues.any { it.type == GraphIssueType.INCOMPATIBLE_VERSION })
        assertTrue(validation.warnings.any { it.type == GraphIssueType.INCOMPATIBLE_VERSION })
    }

    @Test
    fun `cycles are detected and reported`() {
        val graph = ModuleDependencyGraph()
        graph.update(node("a", dependencies = listOf(DependencyRequirement("b"))))
        graph.update(node("b", dependencies = listOf(DependencyRequirement("c"))))
        graph.update(node("c", dependencies = listOf(DependencyRequirement("a"))))

        val cycle = graph.findCycle()
        assertNotNull(cycle)
        assertTrue(cycle.size >= 2)

        val validation = graph.validate()
        assertFalse(validation.isValid)
        assertTrue(validation.blockingIssues.any { it.type == GraphIssueType.CIRCULAR_DEPENDENCY })
    }

    @Test
    fun `duplicate exported packages are blocking`() {
        val graph = ModuleDependencyGraph()
        graph.update(node("a", exports = listOf("net.lazz.api")))
        graph.update(node("b", exports = listOf("net.lazz.api")))

        val validation = graph.validate(setOf("a", "b"))
        assertFalse(validation.isValid)
        assertTrue(validation.blockingIssues.any { it.type == GraphIssueType.DUPLICATE_EXPORT })
    }

    @Test
    fun `safe plan includes all transitive dependents in load and reverse unload order`() {
        val graph = ModuleDependencyGraph()
        graph.update(node("pvp"))
        graph.update(node("combat", dependencies = listOf(DependencyRequirement("pvp"))))
        graph.update(node("ranking", dependencies = listOf(DependencyRequirement("combat"))))
        graph.update(node("arena", dependencies = listOf(DependencyRequirement("pvp"))))
        graph.update(node("independent"))

        val plan = graph.planReload("pvp", ReloadStrategy.SAFE, setOf("pvp", "combat", "ranking", "arena", "independent"))

        assertTrue(plan.canProceed)
        assertEquals(setOf("pvp", "combat", "ranking", "arena"), plan.affected.toSet())
        assertEquals(plan.loadOrder.asReversed(), plan.unloadOrder)
        assertFalse(plan.affected.contains("independent"))
    }

    @Test
    fun `isolated plan is rejected when any dependent exists`() {
        val graph = ModuleDependencyGraph()
        graph.update(node("pvp"))
        graph.update(node("combat", dependencies = listOf(DependencyRequirement("pvp"))))

        val plan = graph.planReload("pvp", ReloadStrategy.ISOLATED, setOf("pvp", "combat"))
        assertFalse(plan.canProceed)
        assertTrue(plan.issues.any { it.message.contains("ISOLATED") })
    }

    @Test
    fun `isolated plan succeeds without dependents`() {
        val graph = ModuleDependencyGraph()
        graph.update(node("independent"))

        val plan = graph.planReload("independent", ReloadStrategy.ISOLATED, setOf("independent"))
        assertTrue(plan.canProceed)
        assertEquals(listOf("independent"), plan.affected)
    }

    @Test
    fun `plan is not blocked by an unrelated inactive module with a missing dependency`() {
        val graph = ModuleDependencyGraph()
        graph.update(node("target"))
        graph.update(node("broken", dependencies = listOf(DependencyRequirement("absent", required = true))))

        val plan = graph.planReload("target", ReloadStrategy.SAFE, setOf("target"))
        assertTrue(plan.canProceed, plan.issues.toString())
    }

    @Test
    fun `hundreds of modules resolve without quadratic blowup`() {
        val graph = ModuleDependencyGraph()
        graph.update(node("m0"))

        for (i in 1 until 300) {
            graph.update(
                node(
                    "m$i",
                    dependencies = listOf(DependencyRequirement("m${i - 1}"))
                )
            )
        }

        val order = graph.topologicalOrder()
        assertEquals(300, order.size)
        assertEquals("m0", order.first())
        assertEquals("m299", order.last())
    }
}
