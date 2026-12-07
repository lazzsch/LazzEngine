package net.lazz.core.services.user.repository.adapter

internal object DataDocumentPaths {

    fun get(root: Map<String, Any?>, path: String): Any? {
        val segments = pathSegments(path)
        if (segments.isEmpty()) return null

        var current: Any? = root

        for (segment in segments) {
            val map = current as? Map<*, *> ?: return null
            current = map[segment]
        }

        return current
    }

    fun set(root: MutableMap<String, Any?>, path: String, value: Any?) {
        val segments = pathSegments(path)
        if (segments.isEmpty()) return

        if (segments.size == 1) {
            val key = segments.first()
            if (value == null) root.remove(key) else root[key] = value
            return
        }

        var current = root

        for (index in 0 until segments.lastIndex) {
            val segment = segments[index]
            val next = current[segment]
            val nextMap = when (next) {
                is Map<*, *> -> next.asMutableStringMap()
                else -> mutableMapOf()
            }

            current[segment] = nextMap
            current = nextMap
        }

        val leaf = segments.last()
        if (value == null) {
            current.remove(leaf)
        } else {
            current[leaf] = value
        }
    }

    private fun pathSegments(path: String): List<String> {
        return path.split('.')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    private fun Map<*, *>.asMutableStringMap(): MutableMap<String, Any?> {
        val result = mutableMapOf<String, Any?>()

        for ((key, value) in this) {
            if (key == null) continue
            result[key.toString()] = value
        }

        return result
    }
}
