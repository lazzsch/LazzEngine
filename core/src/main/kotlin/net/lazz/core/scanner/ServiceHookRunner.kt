package net.lazz.core.scanner

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/** Runs native service load hooks transactionally and unwinds partial initialization. */
internal object ServiceHookRunner {
    fun runLoad(
        loadMethods: List<Pair<Any, Method>>,
        disableMethods: List<Pair<Any, Method>>,
        rollback: (Throwable) -> Unit
    ) {
        val completed = mutableListOf<Any>()
        var current: Any? = null
        try {
            for ((instance, method) in loadMethods) {
                current = instance
                invoke(method, instance)
                completed += instance
            }
        } catch (wrapped: Throwable) {
            val failure = (wrapped as? InvocationTargetException)?.targetException ?: wrapped
            val owners = mutableListOf<Any>()
            current?.let(owners::add)
            completed.asReversed().forEach { owner -> if (owners.none { it === owner }) owners += owner }
            owners.forEach { owner ->
                disableMethods.asReversed().filter { it.first === owner }.forEach { (_, method) ->
                    try {
                        invoke(method, owner)
                    } catch (cleanupFailure: Throwable) {
                        failure.addSuppressed((cleanupFailure as? InvocationTargetException)?.targetException ?: cleanupFailure)
                    }
                }
            }
            try {
                rollback(failure)
            } catch (cleanupFailure: Throwable) {
                failure.addSuppressed(cleanupFailure)
            }
            throw failure
        }
    }

    private fun invoke(method: Method, instance: Any) {
        try {
            method.invoke(instance)
        } catch (failure: InvocationTargetException) {
            throw failure.targetException
        }
    }
}
