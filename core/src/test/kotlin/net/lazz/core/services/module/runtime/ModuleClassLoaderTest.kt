package net.lazz.core.services.module.runtime

import net.lazz.core.reflection.ClassAccessor
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ModuleClassLoaderTest {

    private val providerSources = mapOf(
        "test/api/Greeter.java" to """
            package test.api;
            public interface Greeter {
                String greet();
            }
        """.trimIndent(),
        "test/impl/GreeterImpl.java" to """
            package test.impl;
            public class GreeterImpl implements test.api.Greeter {
                public String greet() { return "provider-v1"; }
            }
        """.trimIndent(),
        "test/internal/Secret.java" to """
            package test.internal;
            public class Secret {
                public static String value() { return "provider-secret"; }
            }
        """.trimIndent()
    )

    private fun root(): File = Files.createTempDirectory("lazz-loader-test").toFile()

    @Test
    fun `consumer sees the exact same API class identity as the provider`() {
        val root = root()

        val provider = JavaJarBuilder.build(
            root,
            "provider.jar",
            providerSources,
            includePrefixes = listOf("test.api", "test.impl", "test.internal")
        )

        val consumer = JavaJarBuilder.build(
            root,
            "consumer.jar",
            mapOf(
                "test/consumer/Consumer.java" to """
                    package test.consumer;
                    public class Consumer {
                        private final test.api.Greeter greeter;
                        public Consumer(test.api.Greeter greeter) { this.greeter = greeter; }
                        public String call() { return greeter.greet(); }
                    }
                """.trimIndent()
            ),
            classpath = listOf(provider.classesDir),
            includePrefixes = listOf("test.consumer")
        )

        val parent = javaClass.classLoader
        val providerLoader = ModuleClassLoader(
            moduleId = "provider",
            urls = arrayOf(provider.jar.toURI().toURL()),
            parent = parent
        )

        val apiClass = providerLoader.loadClass("test.api.Greeter")
        val implClass = providerLoader.loadClass("test.impl.GreeterImpl")
        val impl = implClass.getConstructor().newInstance()

        val consumerLoader = ModuleClassLoader(
            moduleId = "consumer",
            urls = arrayOf(consumer.jar.toURI().toURL()),
            parent = parent,
            sharedPackages = mapOf("test.api" to providerLoader)
        )

        assertSame(apiClass, consumerLoader.loadClass("test.api.Greeter"))

        val consumerClass = consumerLoader.loadClass("test.consumer.Consumer")
        val constructor = consumerClass.getConstructor(apiClass)
        val instance = constructor.newInstance(impl)

        assertEquals("provider-v1", consumerClass.getMethod("call").invoke(instance))

        providerLoader.close()
        consumerLoader.close()
    }

    @Test
    fun `private classes stay isolated between two module generations`() {
        val root = root()

        val first = JavaJarBuilder.build(
            root,
            "first.jar",
            mapOf(
                "test/internal/Secret.java" to """
                    package test.internal;
                    public class Secret { public static String value() { return "first"; } }
                """.trimIndent()
            ),
            includePrefixes = listOf("test.internal")
        )

        val second = JavaJarBuilder.build(
            root,
            "second.jar",
            mapOf(
                "test/internal/Secret.java" to """
                    package test.internal;
                    public class Secret { public static String value() { return "second"; } }
                """.trimIndent()
            ),
            includePrefixes = listOf("test.internal")
        )

        val parent = javaClass.classLoader
        val firstLoader = ModuleClassLoader("first", arrayOf(first.jar.toURI().toURL()), parent)
        val secondLoader = ModuleClassLoader("second", arrayOf(second.jar.toURI().toURL()), parent)

        val firstClass = firstLoader.loadClass("test.internal.Secret")
        val secondClass = secondLoader.loadClass("test.internal.Secret")

        assertNotSame(firstClass, secondClass)
        assertEquals("first", firstClass.getMethod("value").invoke(null))
        assertEquals("second", secondClass.getMethod("value").invoke(null))

        firstLoader.close()
        secondLoader.close()
    }

    @Test
    fun `duplicate exported packages are rejected`() {
        val registry = SharedApiRegistry()
        val root = root()
        val module = JavaJarBuilder.build(
            root,
            "one.jar",
            mapOf("test/api/Api.java" to "package test.api; public interface Api {}"),
            includePrefixes = listOf("test.api")
        )

        val loader = ModuleClassLoader("one", arrayOf(module.jar.toURI().toURL()), javaClass.classLoader)
        val other = ModuleClassLoader("two", arrayOf(module.jar.toURI().toURL()), javaClass.classLoader)

        registry.declare("one", 1, listOf("test.api"), loader)

        assertFailsWith<DuplicateSharedPackageException> {
            registry.declare("two", 1, listOf("test.api"), other)
        }

        registry.remove("one")
        registry.declare("two", 2, listOf("test.api"), other)

        loader.close()
        other.close()
    }

    @Test
    fun `engine reflection caches do not retain module classes`() {
        val root = root()
        val module = JavaJarBuilder.build(
            root,
            "reflection.jar",
            mapOf(
                "test/internal/Reflective.java" to """
                    package test.internal;
                    public class Reflective { public String hello() { return "hi"; } }
                """.trimIndent()
            ),
            includePrefixes = listOf("test.internal")
        )

        val loader = ModuleClassLoader("reflection", arrayOf(module.jar.toURI().toURL()), javaClass.classLoader)
        val before = ClassAccessor.getCacheSize()

        val clazz = ClassAccessor.getClass("test.internal.Reflective", loader)
        assertEquals("hi", clazz!!.getConstructor().newInstance().let {
            clazz.getMethod("hello").invoke(it)
        })

        // The module class is cached inside its own loader, never in the engine-wide cache.
        assertEquals(before, ClassAccessor.getCacheSize())
        assertTrue(loader.cachedClassCount() > 0)

        ClassAccessor.clearCache(loader)
        assertEquals(0, loader.cachedClassCount())

        loader.close()
    }
}
