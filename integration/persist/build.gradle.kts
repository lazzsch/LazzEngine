plugins {
    id("org.jetbrains.kotlin.jvm")
}

dependencies {
    implementation("com.h2database:h2:2.3.232")
}

tasks.named<Jar>("jar") {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(configurations.runtimeClasspath.map { files -> files.map { zipTree(it) } })
}
