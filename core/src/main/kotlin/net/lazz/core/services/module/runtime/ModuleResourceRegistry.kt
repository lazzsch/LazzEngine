package net.lazz.core.services.module.runtime

import java.util.LinkedHashMap

data class ResourceCloseFailure(
    val resource: String,
    val error: String
)

data class ResourceCloseReport(
    val moduleId: String,
    val closed: List<String>,
    val failures: List<ResourceCloseFailure>,
    val durationMs: Long
) {
    val success: Boolean
        get() = failures.isEmpty()
}

private data class RegisteredResource(
    val name: String,
    val closer: () -> Unit
)

/**
 * Per-module resource registry.
 *
 * Modules register every engine-owned resource here (listeners, tasks, executors,
 * HTTP clients, ...). Resources are closed in reverse registration order, exactly once.
 * Closing is exception-safe: a failing resource does not prevent the others from being
 * released, and the failures are returned to the caller for diagnostics.
 *
 * This registry cannot release resources a module creates outside of it. That
 * cooperation requirement is documented in MODULE_DEVELOPMENT.md.
 */
class ModuleResourceRegistry(
    val moduleId: String
) {
    private val lock = Any()
    private val resources = LinkedHashMap<Long, RegisteredResource>()
    private var nextId = 0L

    @Volatile
    private var closed = false

    val isClosed: Boolean
        get() = closed

    fun activeCount(): Int = synchronized(lock) { resources.size }

    fun activeNames(): List<String> = synchronized(lock) { resources.values.map { it.name } }

    fun <T : AutoCloseable> register(name: String, resource: T): T {
        registerAction(name) { resource.close() }
        return resource
    }

    fun registerAction(name: String, closer: () -> Unit) {
        synchronized(lock) {
            check(!closed) {
                "Cannot register resource '$name' on module '$moduleId': registry is already closed"
            }

            resources[nextId++] = RegisteredResource(name, closer)
        }
    }

    fun closeAll(): ResourceCloseReport {
        val start = System.currentTimeMillis()
        val toClose: List<RegisteredResource>

        synchronized(lock) {
            if (closed) {
                return ResourceCloseReport(moduleId, emptyList(), emptyList(), 0)
            }
            closed = true
            toClose = resources.values.toList().asReversed()
            resources.clear()
        }

        val closedNames = mutableListOf<String>()
        val failures = mutableListOf<ResourceCloseFailure>()

        toClose.forEach { resource ->
            try {
                resource.closer()
                closedNames += resource.name
            } catch (ex: Throwable) {
                failures += ResourceCloseFailure(
                    resource = resource.name,
                    error = "${ex.javaClass.simpleName}: ${ex.message ?: "no message"}"
                )
            }
        }

        return ResourceCloseReport(
            moduleId = moduleId,
            closed = closedNames,
            failures = failures,
            durationMs = System.currentTimeMillis() - start
        )
    }
}
