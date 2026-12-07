package net.lazz.core.services.module.runtime

import net.lazz.core.reflection.ClassAccessor
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import java.lang.ref.WeakReference
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ModuleClassLoaderCycleTest {

    private fun buildModule(): BuiltJar {
        val root = Files.createTempDirectory("lazz-cycle").toFile()
        return JavaJarBuilder.build(
            root,
            "cycle.jar",
            mapOf(
                "test/api/Contract.java" to "package test.api; public interface Contract { String value(); }",
                "test/impl/Impl.java" to """
                    package test.impl;
                    public class Impl implements test.api.Contract {
                        public String value() { return "v1"; }
                    }
                """.trimIndent()
            ),
            includePrefixes = listOf("test.api", "test.impl")
        )
    }

    @Test
    fun `100 consecutive loader generations leave no engine-owned references`() {
        val built = buildModule()
        val registry = SharedApiRegistry()
        val beforeCache = ClassAccessor.getCacheSize()

        repeat(100) { generation ->
            val loader = ModuleClassLoader(
                moduleId = "cycle",
                urls = arrayOf(built.jar.toURI().toURL()),
                parent = javaClass.classLoader
            )

            try {
                registry.declare("cycle", generation.toLong(), listOf("test.api"), loader)

                val contract = loader.loadClass("test.api.Contract")
                assertSame(contract, loader.loadClass("test.api.Contract"))
                assertEquals("v1", loader.loadClass("test.impl.Impl")
                    .getConstructor()
                    .newInstance()
                    .let { instance -> contract.getMethod("value").invoke(instance) })

                ClassAccessor.getClass("test.impl.Impl", loader)
                assertTrue(loader.cachedClassCount() > 0)
            } finally {
                registry.remove("cycle")
                ClassAccessor.clearCache(loader)
                loader.close()
            }
        }

        assertTrue(registry.snapshot().isEmpty())
        assertEquals(beforeCache, ClassAccessor.getCacheSize())
    }

    @Test
    @Tag("gc")
    @EnabledIfSystemProperty(named = "lazz.gc.test", matches = "true")
    fun `weak references show old generation loaders are collectable`() {
        val built = buildModule()
        val references = mutableListOf<WeakReference<ClassLoader>>()

        repeat(50) { generation ->
            var loader: ModuleClassLoader? = ModuleClassLoader(
                moduleId = "gc",
                urls = arrayOf(built.jar.toURI().toURL()),
                parent = javaClass.classLoader
            )
            loader!!.loadClass("test.impl.Impl")
            references += WeakReference(loader)
            loader.close()
            loader = null
        }

        var collected = 0
        repeat(30) {
            System.gc()
            Thread.sleep(25)
            collected = references.count { it.get() == null }
            if (collected == references.size) return@repeat
        }

        println("GC probe: collected $collected/${references.size} old class loaders")
        assertTrue(collected > 0, "No old loader was collected; inspect for engine-owned strong references")
    }

    @Test
    @Tag("stress")
    @EnabledIfSystemProperty(named = "lazz.stress", matches = "true")
    fun `1000 consecutive loader generations stress`() {
        val built = buildModule()
        val registry = SharedApiRegistry()

        repeat(1_000) { generation ->
            val loader = ModuleClassLoader(
                moduleId = "stress",
                urls = arrayOf(built.jar.toURI().toURL()),
                parent = javaClass.classLoader
            )

            registry.declare("stress", generation.toLong(), listOf("test.api"), loader)
            loader.loadClass("test.impl.Impl")
            ClassAccessor.getClass("test.impl.Impl", loader)

            registry.remove("stress")
            ClassAccessor.clearCache(loader)
            loader.close()
        }

        assertTrue(registry.snapshot().isEmpty())
    }
}
