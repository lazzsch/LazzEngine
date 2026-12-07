package net.lazz.core.services.module.service.annotation

/**
 * Deprecated compatibility alias for [ModuleSoftDepend].
 *
 * New code must use `@ModuleSoftDepend`.
 */
@Deprecated(
    message = "Use @ModuleSoftDepend",
    replaceWith = ReplaceWith(
        "ModuleSoftDepend",
        "net.lazz.core.services.module.service.annotation.ModuleSoftDepend"
    )
)
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class SoftDepend(
    vararg val value: String
)
