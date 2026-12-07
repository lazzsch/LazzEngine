package net.lazz.core.services.module.model

import net.lazz.core.services.module.runtime.DependencyRequirement
import net.lazz.core.services.module.runtime.ModuleGraphNode
import net.lazz.core.services.module.runtime.VersionConstraint

data class ModuleDescription(
    val id: String,
    val name: String,
    val main: String,
    val packageName: String,
    val version: String,

    /** Legacy required module ids. Kept for compatibility with existing descriptors. */
    val depends: List<String> = emptyList(),

    /** Legacy optional module ids. Kept for compatibility with existing descriptors. */
    val softDepends: List<String> = emptyList(),

    val pluginDepends: List<String> = emptyList(),
    val pluginSoftDepends: List<String> = emptyList(),

    /** Version-aware dependency requirements. Supersedes depends/softDepends when present. */
    val dependencies: List<DependencyRequirement> = emptyList(),

    /** Packages this module exposes to declared dependents. */
    val exports: List<String> = emptyList()
) {

    /**
     * Normalized requirements. Legacy annotation/YAML ids become unconstrained
     * requirements so old modules keep working, while new descriptors can declare
     * semver ranges.
     */
    fun requirements(): List<DependencyRequirement> {
        val result = LinkedHashMap<String, DependencyRequirement>()

        dependencies.forEach { requirement ->
            result[requirement.name.lowercase()] = requirement
        }

        depends.forEach { dependency ->
            result.putIfAbsent(
                dependency.lowercase(),
                DependencyRequirement(dependency, VersionConstraint.ANY, required = true)
            )
        }

        softDepends.forEach { dependency ->
            result.putIfAbsent(
                dependency.lowercase(),
                DependencyRequirement(dependency, VersionConstraint.ANY, required = false)
            )
        }

        return result.values.toList()
    }

    fun requiredDependencies(): List<DependencyRequirement> = requirements().filter { it.required }

    fun optionalDependencies(): List<DependencyRequirement> = requirements().filterNot { it.required }

    fun toGraphNode(): ModuleGraphNode = ModuleGraphNode(
        id = id,
        version = version,
        dependencies = requirements(),
        exports = exports
    )
}
