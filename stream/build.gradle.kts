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
