package net.lazz.core.services.task.monitor

enum class TaskRuntimeType {
    SYNC,
    ASYNC
}

enum class TaskLifecycleState {
    ACTIVE,
    FINISHED,
    CANCELLED,
    FAILED
}

data class TaskLifecycleEvent(
    val name: String,
    val state: TaskLifecycleState,
    val runtime: TaskRuntimeType,
    val timestampMillis: Long = System.currentTimeMillis(),
    val durationMs: Long? = null,
    val reason: String? = null
)
