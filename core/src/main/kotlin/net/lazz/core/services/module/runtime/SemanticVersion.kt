package net.lazz.core.services.module.runtime

/**
 * Semantic version (MAJOR.MINOR.PATCH) with an optional pre-release suffix.
 * Build metadata after '+' is accepted and ignored for ordering.
 */
data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null
) : Comparable<SemanticVersion> {

    override fun compareTo(other: SemanticVersion): Int {
        major.compareTo(other.major).let { if (it != 0) return it }
        minor.compareTo(other.minor).let { if (it != 0) return it }
        patch.compareTo(other.patch).let { if (it != 0) return it }

        // A release is newer than any pre-release of the same numeric version.
        return when {
            preRelease == null && other.preRelease == null -> 0
            preRelease == null -> 1
            other.preRelease == null -> -1
            else -> comparePreRelease(preRelease, other.preRelease)
        }
    }

    override fun toString(): String {
        return buildString {
            append(major).append('.').append(minor).append('.').append(patch)
            preRelease?.let { append('-').append(it) }
        }
    }

    companion object {
        private val PATTERN = Regex("""^\s*v?(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?\s*$""")

        fun parse(value: String): SemanticVersion {
            val match = PATTERN.matchEntire(value)
                ?: throw IllegalArgumentException("Invalid semantic version: '$value'")

            return SemanticVersion(
                major = match.groupValues[1].toInt(),
                minor = match.groupValues[2].ifBlank { "0" }.toInt(),
                patch = match.groupValues[3].ifBlank { "0" }.toInt(),
                preRelease = match.groupValues[4].ifBlank { null }
            )
        }

        fun parseOrNull(value: String): SemanticVersion? = runCatching { parse(value) }.getOrNull()

        private fun comparePreRelease(a: String, b: String): Int {
            val left = a.split('.')
            val right = b.split('.')

            for (i in 0 until maxOf(left.size, right.size)) {
                val l = left.getOrNull(i) ?: return -1
                val r = right.getOrNull(i) ?: return 1

                val ln = l.toIntOrNull()
                val rn = r.toIntOrNull()

                val result = when {
                    ln != null && rn != null -> ln.compareTo(rn)
                    ln != null -> -1 // numeric identifiers have lower precedence
                    rn != null -> 1
                    else -> l.compareTo(r)
                }

                if (result != 0) return result
            }

            return 0
        }
    }
}
