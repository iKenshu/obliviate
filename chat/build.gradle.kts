plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin { jvmToolchain(17) }

dependencies {
    api(libs.coroutines.core)
    api(libs.okhttp)
    implementation(libs.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}

// Live smoke test hits Twitch IRC; run with: ./gradlew :chat:test -PliveTests
tasks.test {
    if (!project.hasProperty("liveTests")) exclude("**/*LiveTest*")
    listOf("channel", "twitchId").forEach { k -> project.findProperty(k)?.let { systemProperty(k, it) } }
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true }
}
