package net.lazz.core.services.module.runtime

/**
 * A dependency version constraint.
 *
 * Supported syntax:
 * - `*` or blank: any version
 * - `1.2.3`: exact
 * - `>=1.2.0 <3.0.0`: conjunction separated by spaces
 * - `^1.2.3`: compatible with the same major (>=1.2.3 <2.0.0)
 * - `~1.2.3`: compatible with the same minor (>=1.2.3 <1.3.0)
 * - `>=1.0.0 || <0.5.0`: disjunction
 */
class VersionConstraint private constructor(
    private val groups: List<List<Predicate>>,
    val expression: String
) {

    fun accepts(version: SemanticVersion): Boolean {
        return groups.any { group -> group.all { it.test(version) } }
    }

    fun accepts(version: String): Boolean {
        return SemanticVersion.parseOrNull(version)?.let(::accepts) ?: false
    }

    val isUnbounded: Boolean
        get() = groups.size == 1 && groups[0].isEmpty()

    override fun toString(): String = expression

    private fun interface Predicate {
        fun test(version: SemanticVersion): Boolean
    }

    companion object {
        val ANY = VersionConstraint(listOf(emptyList()), "*")

        fun parse(raw: String?): VersionConstraint {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty() || text == "*" || text.equals("any", ignoreCase = true)) {
                return ANY
            }

            val alternatives = text.split("||").map { it.trim() }.filter { it.isNotEmpty() }

            val groups = alternatives.map { alternative ->
                alternative.split(Regex("\\s+"))
                    .filter { it.isNotBlank() }
                    .map(::parsePredicate)
            }

            return VersionConstraint(groups, text)
        }

        private fun parsePredicate(token: String): Predicate {
            val trimmed = token.trim()
            if (trimmed == "*") return Predicate { true }

            val operator = listOf(">=", "<=", ">", "<", "=", "^", "~")
                .firstOrNull { trimmed.startsWith(it) }

            val versionText = if (operator == null) trimmed else trimmed.removePrefix(operator).trim()
            val version = SemanticVersion.parse(versionText)

            return when (operator) {
                ">=" -> Predicate { it >= version }
                "<=" -> Predicate { it <= version }
                ">" -> Predicate { it > version }
                "<" -> Predicate { it < version }
                "^" -> Predicate {
                    it >= version && it.major == version.major
                }
                "~" -> Predicate {
                    it >= version && it.major == version.major && it.minor == version.minor
                }
                else -> Predicate { it == version }
            }
        }
    }
}

data class DependencyRequirement(
    val name: String,
    val constraint: VersionConstraint = VersionConstraint.ANY,
    val required: Boolean = true
) {
    override fun toString(): String {
        val mode = if (required) "required" else "optional"
        return "$name ${constraint.expression} ($mode)"
    }
}

sealed class VersionCheck {
    data object Compatible : VersionCheck()
    data class Incompatible(val required: VersionConstraint, val actual: String) : VersionCheck()
    data class UnknownVersion(val actual: String) : VersionCheck()

    val isCompatible: Boolean
        get() = this is Compatible
}

object VersionCompatibility {
    fun check(requirement: DependencyRequirement, actualVersion: String?): VersionCheck {
        if (requirement.constraint.isUnbounded) {
            return VersionCheck.Compatible
        }

        if (actualVersion.isNullOrBlank()) {
            return VersionCheck.UnknownVersion(actualVersion.orEmpty())
        }

        val actual = SemanticVersion.parseOrNull(actualVersion)
            ?: return VersionCheck.UnknownVersion(actualVersion)

        return if (requirement.constraint.accepts(actual)) {
            VersionCheck.Compatible
        } else {
            VersionCheck.Incompatible(requirement.constraint, actualVersion)
        }
    }
}
