package net.lazz.core.services.module.api

import java.lang.reflect.Method

/**
 * Reflective bridge used by the deprecated string-based ModuleAPI path.
 *
 * The method cache is a [ClassValue]: it is associated with a Class without keeping
 * that Class (or its module class loader) alive. A per-loader strong map here would be
 * a confirmed memory leak on hot reload.
 */
class ReflectAPI(private val instance: Any) {

    private val methods: Map<String, List<Method>> = methodCache.get(instance.javaClass)

    fun call(method: String, vararg args: Any?): Any? {
        val candidates = methods[method] ?: return null

        val match = candidates
            .mapNotNull { candidate ->
                val score = matchScore(candidate.parameterTypes, args)
                if (score >= 0) candidate to score else null
            }
            .minByOrNull { it.second }
            ?.first ?: return null

        return try {
            match.invoke(instance, *args)
        } catch (ex: Exception) {
            throw RuntimeException(
                "Error invoking '$method' on ${instance.javaClass.name}: ${ex.message}",
                ex
            )
        }
    }

    fun callAuto(method: String, vararg args: Any?): Any? {
        return call(method, *args)
    }

    inline fun <reified T> callAs(method: String, vararg args: Any?): T? {
        return call(method, *args) as? T
    }

    private fun matchScore(types: Array<Class<*>>, args: Array<out Any?>): Int {
        if (types.size != args.size) return -1

        var score = 0
        for (i in types.indices) {
            val value = scoreType(types[i], args[i]) ?: return -1
            score += value
        }
        return score
    }

    private fun scoreType(type: Class<*>, arg: Any?): Int? {
        if (arg == null) {
            return if (!type.isPrimitive) 10 else null
        }

        val argClass = arg.javaClass

        if (type == argClass) return 0
        if (primitiveWrapperMatch(type, argClass)) return 1
        if (type.isAssignableFrom(argClass)) return 2

        return null
    }

    private fun primitiveWrapperMatch(type: Class<*>, arg: Class<*>): Boolean {
        return primitiveToWrapper[type] == arg
    }

    companion object {
        private val methodCache = object : ClassValue<Map<String, List<Method>>>() {
            override fun computeValue(type: Class<*>): Map<String, List<Method>> {
                return type.methods.groupBy { it.name }
            }
        }

        private val primitiveToWrapper = mapOf(
            Int::class.javaPrimitiveType to Int::class.java,
            Double::class.javaPrimitiveType to Double::class.java,
            Float::class.javaPrimitiveType to Float::class.java,
            Long::class.javaPrimitiveType to Long::class.java,
            Boolean::class.javaPrimitiveType to Boolean::class.java,
            Short::class.javaPrimitiveType to Short::class.java,
            Byte::class.javaPrimitiveType to Byte::class.java,
            Char::class.javaPrimitiveType to Char::class.java
        )

        /** Releases the ClassValue entry for a class (used when a loader is discarded). */
        fun clear(type: Class<*>) {
            runCatching { methodCache.remove(type) }
        }
    }
}
