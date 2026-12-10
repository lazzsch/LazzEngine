package net.lazz.core.event

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class EventBus {

    companion object {
        /** Optional engine hook; modules using their own EventBus are still covered. */
        @Volatile
        var failureSink: ((Throwable, String) -> Unit)? = null
    }

    private val listeners = ConcurrentHashMap<Class<*>, CopyOnWriteArrayList<ListenerWrapper<*>>>()
    private val executor = Executors.newCachedThreadPool()

    /**
     * Registrar listener
     */
    fun <T : Event> listen(
        clazz: Class<T>,
        priority: EventPriority,
        ignoreCancelled: Boolean,
        consumer: (T) -> Unit
    ) {
        val wrapper = ListenerWrapper(
            clazz = clazz,
            priority = priority,
            ignoreCancelled = ignoreCancelled,
            consumer = consumer
        )

        listeners.computeIfAbsent(clazz) { CopyOnWriteArrayList() }
            .add(wrapper)

        listeners[clazz]?.sortByDescending { it.priority.level }
    }

    /**
     * Sync
     */
    fun call(event: Event) {
        dispatch(event)
    }

    /**
     * Async
     */
    fun callAsync(event: Event) {
        executor.execute {
            dispatch(event)
        }
    }

    private fun dispatch(event: Event) {

        val eventClass = event.javaClass

        listeners.forEach { (clazz, list) ->

            if (!clazz.isAssignableFrom(eventClass)) return@forEach

            for (wrapper in list) {

                if (event is Cancellable && event.cancelled && wrapper.ignoreCancelled) {
                    continue
                }

                try {
                    @Suppress("UNCHECKED_CAST")
                    (wrapper.consumer as (Event) -> Unit).invoke(event)
                } catch (ex: Exception) {
                    failureSink?.invoke(ex, event.javaClass.name)
                    ex.printStackTrace()
                }
            }
        }
    }
}