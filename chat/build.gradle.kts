plugins {
    alias(libs.plugins.kotlin.jvm)
}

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
    testImplementation(libs.coroutines.test)
}

tasks.test {
    if (!project.hasProperty("liveTests")) exclude("**/*LiveTest*")
    listOf("channel", "twitchId").forEach { k -> project.findProperty(k)?.let { systemProperty(k, it) } }
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true }
}
