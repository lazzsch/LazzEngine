plugins {
    id("org.jetbrains.kotlin.jvm")
}

tasks.named<Jar>("jar") {
    from(rootProject.file("../examples/lazz-pvp-api/build/classes/kotlin/main"))
}
