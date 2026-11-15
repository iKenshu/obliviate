plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(17) }

dependencies {
    api(libs.coroutines.core)
    api(libs.okhttp)
    implementation(libs.serialization.json)
    testImplementation(libs.junit)
}

// Live tests hit gql.twitch.tv and usher; run with: ./gradlew :stream:test -PliveTests [-Pchannel=<login>]
tasks.test {
    if (!project.hasProperty("liveTests")) exclude("**/*LiveTest*")
    project.findProperty("channel")?.let { systemProperty("channel", it) }
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true }
}
