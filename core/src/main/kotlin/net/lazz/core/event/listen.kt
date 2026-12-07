package net.lazz.core.event

inline fun <reified T : Event> EventBus.listen(
    priority: EventPriority = EventPriority.NORMAL,
    ignoreCancelled: Boolean = true,
    noinline consumer: (T) -> Unit
) {
    this.listen(T::class.java, priority, ignoreCancelled, consumer)
}