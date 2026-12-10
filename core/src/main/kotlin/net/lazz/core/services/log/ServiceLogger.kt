package net.lazz.core.services.log

class ServiceLogger(
    private val service: LogService,
    private val prefix: String,
    private val moduleId: String? = null
) : net.lazz.api.module.ModuleLogger {
    override fun info(msg: String) = service.info(prefix, msg)
    override fun debug(msg: String) = service.debug(prefix, msg)

    /**
     * Envia um error que sempre será visível no console
     */
    override fun error(msg: String) = service.error(prefix, msg)

    override fun error(msg: String, throwable: Throwable) =
        service.error(prefix, msg, throwable, moduleId)

    /**
     * Envia um warn que sempre será visível no console
     */
    override fun warn(msg: String) = service.warn(prefix, msg)

    /**
     * Envia um severe que sempre será visível no console
     */
    fun severe(msg: String) = service.warn(prefix, msg)
}
