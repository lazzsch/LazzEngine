package net.lazz.core.services.module.service.annotation

/**
 * Deprecated compatibility alias for [ModuleDepend].
 *
 * New code must use `@ModuleDepend`. This alias exists so modules written against the
 * old annotation keep compiling and loading during the V2 migration window.
 */
@Deprecated(
    message = "Use @ModuleDepend",
    replaceWith = ReplaceWith("ModuleDepend", "net.lazz.core.services.module.service.annotation.ModuleDepend")
)
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class Depend(
    vararg val value: String
)
