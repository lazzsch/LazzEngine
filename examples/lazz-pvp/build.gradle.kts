plugins {
    id("org.jetbrains.kotlin.jvm")
}

// The implementation artifact contains its own public API classes so only this jar
// has to be installed on the server.
tasks.named<Jar>("jar") {
    dependsOn(":lazz-pvp-api:classes")
    from(project(":lazz-pvp-api").layout.buildDirectory.dir("classes/kotlin/main"))
    from(project(":lazz-pvp-api").layout.buildDirectory.dir("classes/java/main"))
}
