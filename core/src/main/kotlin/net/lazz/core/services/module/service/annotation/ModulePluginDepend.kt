package net.lazz.core.services.module.service.annotation

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class ModulePluginDepend(
    vararg val value: String
)