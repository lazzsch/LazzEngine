package net.lazz.core.injector

import net.lazz.core.annotation.Inject
import java.lang.reflect.ParameterizedType
import kotlin.reflect.KClass

object DependencyInjector {

    fun create(clazz: Class<*>, container: IServiceContainer): Any {

        val constructor = clazz.declaredConstructors.firstOrNull()
            ?: throw IllegalStateException("Class ${clazz.simpleName} has no constructor")

        constructor.isAccessible = true

        val params = constructor.parameters.map { param ->

            val type = param.type

            // ================= PROVIDER<T> =================
            if (type == Provider::class.java) {

                val generic = param.parameterizedType as? ParameterizedType
                    ?: throw IllegalStateException(
                        "Provider missing generic type in ${clazz.simpleName}"
                    )

                val actualType = generic.actualTypeArguments.firstOrNull()
                    ?: throw IllegalStateException(
                        "Provider generic type not found in ${clazz.simpleName}"
                    )

                val depClass = (actualType as Class<*>).kotlin

                return@map Provider {
                    container.get(depClass)
                }
            }

            val kClass = type.kotlin

            if (!container.has(kClass)) {
                throw IllegalStateException(
                    "Dependency not found: ${kClass.simpleName} in ${clazz.simpleName}"
                )
            }

            container.get(kClass)
        }.toTypedArray()

        val instance = try {
            constructor.newInstance(*params)
        } catch (ex: Exception) {
            throw IllegalStateException(
                "Failed to instantiate ${clazz.simpleName}: ${ex.message}",
                ex
            )
        }

        inject(instance, container)

        return instance
    }

    fun inject(target: Any, container: IServiceContainer) {

        val clazz = target.javaClass

        clazz.declaredFields.forEach { field ->

            val annotation = field.getAnnotation(Inject::class.java) ?: return@forEach

            val type = field.type
            field.isAccessible = true

            // ================= PROVIDER<T> =================
            if (type == Provider::class.java) {

                val generic = field.genericType as? ParameterizedType
                    ?: throw IllegalStateException(
                        "Provider missing generic type in ${clazz.simpleName}.${field.name}"
                    )

                val actualType = generic.actualTypeArguments.firstOrNull()
                    ?: throw IllegalStateException(
                        "Provider generic type not found in ${clazz.simpleName}.${field.name}"
                    )

                val depClass = (actualType as Class<*>).kotlin

                val provider = Provider {
                    container.get(depClass)
                }

                field.set(target, provider)
                return@forEach
            }

            val kClass: KClass<*> = type.kotlin

            val dependency = when {
                container.has(kClass) -> container.get(kClass)
                annotation.optional -> null
                else -> throw IllegalStateException(
                    "Dependency not found: ${kClass.simpleName} in ${clazz.simpleName}.${field.name}"
                )
            }

            field.set(target, dependency)
        }
    }
}