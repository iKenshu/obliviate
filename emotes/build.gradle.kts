plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(17) }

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
