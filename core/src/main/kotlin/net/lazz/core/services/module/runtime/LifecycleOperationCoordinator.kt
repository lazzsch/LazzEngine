package net.lazz.core.services.module.runtime

/** Serializes lifecycle work without holding a JVM monitor across callbacks or main-thread dispatch. */
internal class LifecycleOperationCoordinator {
    private data class Token(val name: String)
    private val monitor = Object()
    private var owner: Token? = null
    private val current = ThreadLocal<Token?>()
    private val callbackDepth = ThreadLocal.withInitial { 0 }

    fun <T> run(name: String, isMainThread: Boolean, block: () -> T): T {
        if (callbackDepth.get() > 0) {
            throw IllegalStateException("Reentrant lifecycle operation '$name' from a module callback is not allowed")
        }
        val inherited = current.get()
        if (inherited != null && synchronized(monitor) { owner === inherited }) return block()
        val token = synchronized(monitor) {
            while (owner != null) {
                if (isMainThread) throw IllegalStateException("Lifecycle operation '$name' conflicts with '${owner?.name}'")
                monitor.wait()
            }
            Token(name).also { owner = it }
        }
        current.set(token)
        try { return block() } finally {
            current.remove()
            synchronized(monitor) {
                if (owner === token) owner = null
                monitor.notifyAll()
            }
        }
    }

    fun capture(): Any? = current.get()

    @Suppress("UNCHECKED_CAST")
    fun <T> withToken(token: Any?, block: () -> T): T {
        val previous = current.get()
        if (token == null) return block()
        current.set(token as Token)
        return try { block() } finally {
            if (previous == null) current.remove() else current.set(previous)
        }
    }

    fun <T> asCallback(block: () -> T): T {
        callbackDepth.set(callbackDepth.get() + 1)
        return try { block() } finally { callbackDepth.set(callbackDepth.get() - 1) }
    }
}
