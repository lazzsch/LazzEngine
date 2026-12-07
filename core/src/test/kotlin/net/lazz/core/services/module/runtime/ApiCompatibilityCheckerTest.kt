package net.lazz.core.services.module.runtime

import java.nio.file.Files
import java.net.URLClassLoader
import kotlin.test.Test
import kotlin.test.assertTrue

class ApiCompatibilityCheckerTest {

    private fun build(version: String, path: String, source: String): BuiltJar {
        val root = Files.createTempDirectory("lazz-api-compat-$version").toFile()
        return JavaJarBuilder.build(
            root,
            "api-$version.jar",
            mapOf(path to source),
            includePrefixes = listOf(path.substringBeforeLast('/').replace('/', '.'))
        )
    }

    @Test
    fun `adding methods is binary compatible`() {
        val v1 = build(
            "v1",
            "test/api/Service.java",
            "package test.api; public interface Service { String name(); }"
        )
        val v2 = build(
            "v2",
            "test/api/Service.java",
            "package test.api; public interface Service { String name(); String version(); }"
        )

        val issues = ApiCompatibilityChecker.check(
            v1.jar,
            v2.jar,
            listOf("test.api"),
            javaClass.classLoader
        )

        assertTrue(issues.isEmpty(), issues.toString())
    }

    @Test
    fun `removing a method or a return type change is detected`() {
        val v1 = build(
            "v1",
            "test/api/Service.java",
            "package test.api; public interface Service { String name(); int count(); }"
        )
        val v2 = build(
            "v2",
            "test/api/Service.java",
            "package test.api; public interface Service { long count(); }"
        )

        val issues = ApiCompatibilityChecker.check(
            v1.jar,
            v2.jar,
            listOf("test.api"),
            javaClass.classLoader
        )

        assertTrue(issues.any { it.member.contains("name") && it.reason.contains("METHOD_REMOVED") }, issues.toString())
        assertTrue(issues.any { it.member.contains("count") })
    }

    @Test
    fun `removing an exported class is detected`() {
        val v1 = build(
            "v1",
            "test/api/Service.java",
            "package test.api; public interface Service { String name(); }"
        )
        val v2 = build(
            "v2",
            "test/other/Other.java",
            "package test.other; public interface Other { }"
        )

        val issues = ApiCompatibilityChecker.check(
            v1.jar,
            v2.jar,
            listOf("test.api"),
            javaClass.classLoader
        )

        assertTrue(issues.any { it.className == "test.api.Service" })
    }

    @Test
    fun `static to instance and visibility reductions are detected from compiled jars`() {
        val v1 = build(
            "modifiers-v1",
            "test/api/Service.java",
            "package test.api; public class Service { public static String value(){ return \"x\"; } public int count(){ return 1; } }"
        )
        val v2 = build(
            "modifiers-v2",
            "test/api/Service.java",
            "package test.api; public class Service { public String value(){ return \"x\"; } protected int count(){ return 1; } }"
        )
        val issues = ApiCompatibilityChecker.check(v1.jar, v2.jar, listOf("test.api"), javaClass.classLoader)
        assertTrue(issues.any { it.member.contains("value") }, issues.toString())
        assertTrue(issues.any { it.member.contains("count") }, issues.toString())
    }

    @Test
    fun `class to interface and superclass change are detected`() {
        val v1Root = Files.createTempDirectory("lazz-api-class-v1").toFile()
        val v2Root = Files.createTempDirectory("lazz-api-class-v2").toFile()
        val v1 = JavaJarBuilder.build(
            v1Root, "v1.jar", mapOf(
                "test/api/Base.java" to "package test.api; public class Base {}",
                "test/api/Service.java" to "package test.api; public class Service extends Base { public String value(){return \"v\";} }"
            ), includePrefixes = listOf("test.api")
        )
        val v2 = JavaJarBuilder.build(
            v2Root, "v2.jar", mapOf(
                "test/api/Service.java" to "package test.api; public interface Service { String value(); }"
            ), includePrefixes = listOf("test.api")
        )
        val issues = ApiCompatibilityChecker.check(v1.jar, v2.jar, listOf("test.api"), javaClass.classLoader)
        assertTrue(issues.any { it.className == "test.api.Base" })
        assertTrue(issues.any { it.className == "test.api.Service" })
    }

    @Test
    fun `comparison resolves module and parent classpath dependencies`() {
        val dependencyRoot = Files.createTempDirectory("lazz-api-compat-dependency").toFile()
        val dependency = JavaJarBuilder.build(
            dependencyRoot,
            "shared.jar",
            mapOf("shared/Contract.java" to "package shared; public interface Contract { String id(); }")
        )
        val v1 = JavaJarBuilder.build(
            Files.createTempDirectory("lazz-api-compat-dependent-v1").toFile(),
            "v1.jar",
            mapOf("test/api/Service.java" to "package test.api; public interface Service extends shared.Contract { }"),
            classpath = listOf(dependency.jar),
            includePrefixes = listOf("test.api")
        )
        val v2 = JavaJarBuilder.build(
            Files.createTempDirectory("lazz-api-compat-dependent-v2").toFile(),
            "v2.jar",
            mapOf("test/api/Service.java" to "package test.api; public interface Service extends shared.Contract { default String version() { return \"v2\"; } }"),
            classpath = listOf(dependency.jar),
            includePrefixes = listOf("test.api")
        )
        URLClassLoader(arrayOf(dependency.jar.toURI().toURL()), javaClass.classLoader).use { parent ->
            val issues = ApiCompatibilityChecker.check(v1.jar, v2.jar, listOf("test.api"), parent)
            assertTrue(issues.isEmpty(), issues.toString())
        }
    }

    @Test
    fun `field removal class abstractness and method abstractness are rejected`() {
        val v1 = build(
            "abstract-v1",
            "test/api/Service.java",
            "package test.api; public class Service { public int legacy; public String value(){return \"v1\";} }"
        )
        val v2 = build(
            "abstract-v2",
            "test/api/Service.java",
            "package test.api; public abstract class Service { public abstract String value(); }"
        )
        val issues = ApiCompatibilityChecker.check(v1.jar, v2.jar, listOf("test.api"), javaClass.classLoader)
        assertTrue(issues.any { it.member.contains("legacy") }, issues.toString())
        assertTrue(issues.any { it.member.contains("value") || it.member.contains("class/hierarchy") }, issues.toString())
    }

    @Test
    fun `removing inherited and default interface methods is rejected`() {
        val v1Root = Files.createTempDirectory("lazz-api-inherited-v1").toFile()
        val v2Root = Files.createTempDirectory("lazz-api-inherited-v2").toFile()
        val v1 = JavaJarBuilder.build(
            v1Root, "v1.jar", mapOf(
                "test/api/Parent.java" to "package test.api; public interface Parent { String inherited(); }",
                "test/api/Service.java" to "package test.api; public interface Service extends Parent { default String mode(){ return \"default\"; } }"
            ), includePrefixes = listOf("test.api")
        )
        val v2 = JavaJarBuilder.build(
            v2Root, "v2.jar", mapOf(
                "test/api/Parent.java" to "package test.api; public interface Parent { }",
                "test/api/Service.java" to "package test.api; public interface Service extends Parent { String mode(); }"
            ), includePrefixes = listOf("test.api")
        )
        val issues = ApiCompatibilityChecker.check(v1.jar, v2.jar, listOf("test.api"), javaClass.classLoader)
        assertTrue(issues.any { it.member.contains("inherited") }, issues.toString())
        assertTrue(issues.any { it.member.contains("mode") }, issues.toString())
    }
}
