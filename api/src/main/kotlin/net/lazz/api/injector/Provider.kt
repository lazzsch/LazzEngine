package net.lazz.api.injector

/**
 * Lazy direct-reference convenience. The returned value is not leased and is not safe
 * to retain across a provider hot reload. Use ModuleContext.withService for calls that
 * must keep a generation alive through synchronous or asynchronous work.
 */
class Provider<T>(
    private val supplier: () -> T
) {
    fun get(): T = supplier()
}
