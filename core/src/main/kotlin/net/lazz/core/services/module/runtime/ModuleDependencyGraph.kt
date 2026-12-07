package net.lazz.core.services.module.runtime

import java.util.TreeMap
import java.util.TreeSet

data class ModuleGraphNode(
    val id: String,
    val version: String,
    val dependencies: List<DependencyRequirement> = emptyList(),
    val exports: List<String> = emptyList()
) {
    val normalizedId: String
        get() = id.lowercase()

    fun dependency(name: String): DependencyRequirement? =
        dependencies.firstOrNull { it.name.equals(name, ignoreCase = true) }
}

enum class GraphIssueType {
    MISSING_REQUIRED_DEPENDENCY,
    MISSING_OPTIONAL_DEPENDENCY,
    INCOMPATIBLE_VERSION,
    UNKNOWN_VERSION,
    CIRCULAR_DEPENDENCY,
    DUPLICATE_EXPORT,
    UNKNOWN_MODULE
}

data class GraphIssue(
    val type: GraphIssueType,
    val moduleId: String,
    val message: String,
    val blocking: Boolean
)

data class GraphValidation(
    val issues: List<GraphIssue>
) {
    val blockingIssues: List<GraphIssue>
        get() = issues.filter { it.blocking }

    val warnings: List<GraphIssue>
        get() = issues.filterNot { it.blocking }

    val isValid: Boolean
        get() = blockingIssues.isEmpty()

    fun describe(): String = issues.joinToString("; ") { it.message }
}

enum class ReloadStrategy {
    /** Reload the target and every active dependent, in dependency order. */
    SAFE,

    /** Reload only the target; blocked if the graph contains any dependent. */
    ISOLATED
}

data class ReloadPlan(
    val target: String,
    val strategy: ReloadStrategy,
    val affected: List<String>,
    val loadOrder: List<String>,
    val unloadOrder: List<String>,
    val issues: List<GraphIssue>,
    val warnings: List<GraphIssue>
) {
    val canProceed: Boolean
        get() = issues.none { it.blocking }

    val isSingleModule: Boolean
        get() = affected.size <= 1
}

/**
 * Pure, thread-safe dependency graph. It contains no Bukkit or ClassLoader references,
 * so it can be unit tested without a server and reused by the reload planner.
 */
class ModuleDependencyGraph {

    private val lock = Any()
    private val nodes = TreeMap<String, ModuleGraphNode>()

    fun update(node: ModuleGraphNode) {
        synchronized(lock) {
            nodes[node.normalizedId] = node
        }
    }

    fun updateAll(entries: Collection<ModuleGraphNode>) {
        synchronized(lock) {
            entries.forEach { nodes[it.normalizedId] = it }
        }
    }

    /** Replaces the whole graph atomically (readers never see an empty intermediate state). */
    fun replaceAll(entries: Collection<ModuleGraphNode>) {
        synchronized(lock) {
            nodes.clear()
            entries.forEach { nodes[it.normalizedId] = it }
        }
    }

    fun remove(id: String): ModuleGraphNode? {
        synchronized(lock) {
            return nodes.remove(id.lowercase())
        }
    }

    fun clear() {
        synchronized(lock) {
            nodes.clear()
        }
    }

    fun node(id: String): ModuleGraphNode? {
        synchronized(lock) {
            return nodes[id.lowercase()]
        }
    }

    fun contains(id: String): Boolean = node(id) != null

    fun all(): List<ModuleGraphNode> {
        synchronized(lock) {
            return nodes.values.toList()
        }
    }

    /**
     * Validates the graph. [activeIds] limits the version/export checks to modules that
     * are actually active; missing dependencies are always checked for every node so the
     * admin can see a broken install before enabling it.
     */
    fun validate(activeIds: Set<String>? = null): GraphValidation {
        val snapshot = all()
        val byId = snapshot.associateBy { it.normalizedId }
        val active = activeIds?.map { it.lowercase() }?.toSet()
            ?: snapshot.map { it.normalizedId }.toSet()
        val issues = mutableListOf<GraphIssue>()

        snapshot.forEach { node ->
            if (node.normalizedId !in active) return@forEach

            node.dependencies.forEach { requirement ->
                val dependency = byId[requirement.name.lowercase()]

                if (dependency == null) {
                    issues += GraphIssue(
                        type = if (requirement.required) {
                            GraphIssueType.MISSING_REQUIRED_DEPENDENCY
                        } else {
                            GraphIssueType.MISSING_OPTIONAL_DEPENDENCY
                        },
                        moduleId = node.id,
                        message = if (requirement.required) {
                            "Module '${node.id}' requires missing module '${requirement.name}'"
                        } else {
                            "Module '${node.id}' declares optional dependency '${requirement.name}' which is not installed"
                        },
                        blocking = requirement.required
                    )
                    return@forEach
                }

                when (val check = VersionCompatibility.check(requirement, dependency.version)) {
                    VersionCheck.Compatible -> Unit
                    is VersionCheck.Incompatible -> issues += GraphIssue(
                        type = GraphIssueType.INCOMPATIBLE_VERSION,
                        moduleId = node.id,
                        message = "Module '${node.id}' requires ${requirement.name} ${requirement.constraint}, found ${dependency.version}",
                        blocking = requirement.required
                    )
                    is VersionCheck.UnknownVersion -> issues += GraphIssue(
                        type = GraphIssueType.UNKNOWN_VERSION,
                        moduleId = node.id,
                        message = "Module '${node.id}' cannot verify version '${check.actual}' of '${requirement.name}'",
                        blocking = requirement.required
                    )
                }
            }
        }

        findCycle()?.let { cycle ->
            issues += GraphIssue(
                type = GraphIssueType.CIRCULAR_DEPENDENCY,
                moduleId = cycle.first(),
                message = "Circular dependency: ${cycle.joinToString(" -> ")}",
                blocking = true
            )
        }

        val exports = mutableMapOf<String, MutableList<String>>()
        snapshot.filter { it.normalizedId in active }.forEach { node ->
            node.exports.forEach { pkg ->
                exports.getOrPut(pkg) { mutableListOf() }.add(node.id)
            }
        }

        exports.filterValues { it.size > 1 }.forEach { (pkg, owners) ->
            issues += GraphIssue(
                type = GraphIssueType.DUPLICATE_EXPORT,
                moduleId = owners.joinToString(", "),
                message = "Public package '$pkg' is exported by multiple active modules: ${owners.joinToString(", ")}",
                blocking = true
            )
        }

        return GraphValidation(issues)
    }

    /**
     * Topological order for the requested scope (all known modules by default).
     * Missing dependencies are ignored here; call [validate] first to report them.
     */
    fun topologicalOrder(scope: Set<String>? = null): List<String> {
        val snapshot = all()
        val byId = snapshot.associateBy { it.normalizedId }
        val requested = scope?.map { it.lowercase() }?.toSet() ?: byId.keys
        val result = mutableListOf<String>()
        val visited = mutableSetOf<String>()

        fun visit(id: String, stack: LinkedHashSet<String>) {
            if (id in visited) return
            if (!stack.add(id)) {
                val cycle = stack.dropWhile { it != id } + id
                throw IllegalStateException("Circular dependency: ${cycle.joinToString(" -> ")}")
            }

            val node = byId[id]

            if (node != null) {
                node.dependencies
                    .filter { it.required || byId.containsKey(it.name.lowercase()) }
                    .map { it.name.lowercase() }
                    .filter { it in requested }
                    .sorted()
                    .forEach { dependency -> visit(dependency, stack) }
            }

            stack.remove(id)
            visited.add(id)

            if (id in requested) {
                result.add(byId[id]?.id ?: id)
            }
        }

        requested.sorted().forEach { visit(it, LinkedHashSet()) }
        return result
    }

    fun dependenciesOf(
        id: String,
        transitive: Boolean = true,
        includeOptional: Boolean = true
    ): Set<String> {
        val byId = all().associateBy { it.normalizedId }
        val result = TreeSet<String>()
        val visited = mutableSetOf<String>()

        fun walk(current: String) {
            if (!visited.add(current)) return
            val node = byId[current] ?: return

            node.dependencies
                .filter { includeOptional || it.required }
                .forEach { requirement ->
                    val dependencyId = requirement.name.lowercase()
                    val dependency = byId[dependencyId]
                    if (dependency != null) {
                        result.add(dependency.id)
                        if (transitive) walk(dependencyId)
                    }
                }
        }

        walk(id.lowercase())
        return result
    }

    fun directDependents(id: String): Set<String> {
        val target = id.lowercase()
        return all()
            .filter { node ->
                node.dependencies.any { it.name.equals(target, ignoreCase = true) }
            }
            .map { it.id }
            .toSortedSet()
    }

    fun transitiveDependents(id: String): Set<String> {
        val result = TreeSet<String>()
        val visited = mutableSetOf(id.lowercase())

        fun walk(current: String) {
            directDependents(current).forEach { dependent ->
                val key = dependent.lowercase()
                if (visited.add(key)) {
                    result.add(dependent)
                    walk(key)
                }
            }
        }

        walk(id.lowercase())
        return result
    }

    fun dependentsOf(id: String, transitive: Boolean = true): Set<String> {
        return if (transitive) transitiveDependents(id) else directDependents(id)
    }

    /**
     * Builds a reload plan. For SAFE the affected set is the target plus all
     * dependents (direct and indirect). For ISOLATED any dependent blocks the plan.
     */
    fun planReload(
        target: String,
        strategy: ReloadStrategy = ReloadStrategy.SAFE,
        activeIds: Set<String>? = null
    ): ReloadPlan {
        val targetNode = node(target)
        val issues = mutableListOf<GraphIssue>()
        val warnings = mutableListOf<GraphIssue>()
        val active = activeIds?.map { it.lowercase() }?.toSet()
            ?: all().map { it.normalizedId }.toSet()

        if (targetNode == null) {
            issues += GraphIssue(
                type = GraphIssueType.UNKNOWN_MODULE,
                moduleId = target,
                message = "Module '$target' is not installed",
                blocking = true
            )
            return ReloadPlan(target, strategy, emptyList(), emptyList(), emptyList(), issues, warnings)
        }

        val validation = validate(active)
        issues += validation.blockingIssues
        warnings += validation.warnings

        val affectedIds: Set<String> = when (strategy) {
            ReloadStrategy.SAFE -> {
                val activeDependents = transitiveDependents(target).filter { it.lowercase() in active }
                (activeDependents + target).toSet()
            }
            ReloadStrategy.ISOLATED -> {
                val allDependents = dependentsOf(target, transitive = false) +
                    transitiveDependents(target)
                if (allDependents.isNotEmpty()) {
                    issues += GraphIssue(
                        type = GraphIssueType.CIRCULAR_DEPENDENCY,
                        moduleId = target,
                        message = "ISOLATED reload of '$target' is unsafe: dependent module(s) " +
                            allDependents.joinToString(", ") + " still reference its API",
                        blocking = true
                    )
                }
                setOf(target)
            }
        }

        val loadOrder = runCatching {
            topologicalOrder(affectedIds.map { it.lowercase() }.toSet())
        }.getOrElse { ex ->
            issues += GraphIssue(
                type = GraphIssueType.CIRCULAR_DEPENDENCY,
                moduleId = target,
                message = ex.message ?: "Unable to order reload graph",
                blocking = true
            )
            emptyList()
        }

        return ReloadPlan(
            target = targetNode.id,
            strategy = strategy,
            affected = loadOrder,
            loadOrder = loadOrder,
            unloadOrder = loadOrder.asReversed(),
            issues = issues.distinctBy { it.type to it.message },
            warnings = warnings.distinctBy { it.type to it.message }
        )
    }

    /** Returns one cycle path, or null when the graph is acyclic. */
    fun findCycle(): List<String>? {
        val byId = all().associateBy { it.normalizedId }
        val white = byId.keys.toMutableSet()
        val gray = mutableSetOf<String>()
        val black = mutableSetOf<String>()
        val path = mutableListOf<String>()

        fun dfs(id: String): List<String>? {
            if (id in black) return null
            if (!white.remove(id) && id in gray) {
                val start = path.indexOf(id)
                return if (start >= 0) path.subList(start, path.size) + id else listOf(id, id)
            }

            gray.add(id)
            path.add(id)

            val node = byId[id]
            node?.dependencies?.forEach { requirement ->
                val dependency = requirement.name.lowercase()
                if (dependency in byId) {
                    dfs(dependency)?.let { return it }
                }
            }

            path.removeAt(path.lastIndex)
            gray.remove(id)
            black.add(id)
            return null
        }

        byId.keys.sorted().forEach { id ->
            if (id !in black) {
                dfs(id)?.let { return it }
            }
        }

        return null
    }
}
