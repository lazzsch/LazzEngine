package net.lazz.core.event

class ListenerWrapper<T : Event>(
    val clazz: Class<T>,
    val priority: EventPriority,
    val ignoreCancelled: Boolean,
    val consumer: (T) -> Unit
)