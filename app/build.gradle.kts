import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Twitch client id for the Device Code Grant (register one on dev.twitch.tv). Kept out of git:
// set `twitch.clientId` in local.properties, or the TWITCH_CLIENT_ID environment variable.
val twitchClientId: String = Properties().also { props ->
    rootProject.file("local.properties").takeIf { it.exists() }?.reader()?.use(props::load)
}.getProperty("twitch.clientId") ?: System.getenv("TWITCH_CLIENT_ID")
    ?: error("Missing Twitch client id: add twitch.clientId=<id> to local.properties (see local.properties.example)")

android {
    namespace = "io.github.ttvclient.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.ttvclient"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // Fixed test channel; override at launch with: adb shell am start ... --es channel <login>
        buildConfigField("String", "DEFAULT_CHANNEL", "\"ohnepixel\"")
        buildConfigField("String", "TWITCH_CLIENT_ID", "\"$twitchClientId\"")
    }

    buildTypes {
        release {
            // Profile release builds, not debug: debug Compose is several times slower.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Local testing only. Replace with a real keystore before publishing on GitHub.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(project(":api"))
    implementation(project(":chat"))
    implementation(project(":emotes"))
    implementation(project(":stream"))
    implementation(libs.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.tv.material)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.gif)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.ui)
    implementation(libs.zxing.core)
}
