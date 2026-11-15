plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// Java 17 bytecode, built by whatever JDK runs Gradle (no separate JDK 17 install needed).
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    api(project(":chat"))
    api(libs.coroutines.core)
    implementation(libs.serialization.json)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}

// Live tests hit 7TV/BTTV/FFZ; run with: ./gradlew :emotes:test -PliveTests
tasks.test {
    if (!project.hasProperty("liveTests")) exclude("**/*LiveTest*")
    listOf("channel", "twitchId").forEach { k -> project.findProperty(k)?.let { systemProperty(k, it) } }
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true }
}
