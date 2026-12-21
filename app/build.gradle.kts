import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val twitchClientId: String = Properties().also { props ->
    rootProject.file("local.properties").takeIf { it.exists() }?.reader()?.use(props::load)
}.getProperty("twitch.clientId") ?: System.getenv("TWITCH_CLIENT_ID")
    ?: error("Missing Twitch client id: add twitch.clientId=<id> to local.properties (see local.properties.example)")

fun git(vararg args: String): String? = runCatching {
    providers.exec { commandLine("git", *args); isIgnoreExitValue = true }.standardOutput.asText.get().trim().ifEmpty { null }
}.getOrNull()

val gitVersionName = git("describe", "--tags", "--match", "v[0-9]*")?.removePrefix("v") ?: "0.1.0-dev"
val gitVersionCode = git("rev-list", "--count", "HEAD")?.toIntOrNull() ?: 1

val localProps = Properties().also { props ->
    rootProject.file("local.properties").takeIf { it.exists() }?.reader()?.use(props::load)
}
fun releaseProp(key: String): String? =
    localProps.getProperty("release.$key") ?: System.getenv("RELEASE_" + key.replace(Regex("([A-Z])"), "_$1").uppercase())

composeCompiler {
    if (providers.gradleProperty("compose.reports").isPresent) {
        reportsDestination = layout.buildDirectory.dir("compose-reports")
        metricsDestination = layout.buildDirectory.dir("compose-reports")
    }
}

android {
    namespace = "io.github.ttvclient.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.ttvclient"
        minSdk = 24
        targetSdk = 35
        versionCode = gitVersionCode
        versionName = gitVersionName
        buildConfigField("String", "DEFAULT_CHANNEL", "\"ohnepixel\"")
        buildConfigField("String", "UPDATE_REPO", "\"iKenshu/obliviate\"")
        buildConfigField("String", "TWITCH_CLIENT_ID", "\"$twitchClientId\"")
    }

    signingConfigs {
        create("release") {
            releaseProp("storeFile")?.let { storeFile = file(it) }
            storePassword = releaseProp("storePassword")
            keyAlias = releaseProp("keyAlias")
            keyPassword = releaseProp("keyPassword")
        }
    }

    buildTypes {
        debug {
            // Installs next to the signed release instead of colliding with it.
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (releaseProp("storeFile") != null) "release" else "debug")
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
    // Installs the baseline profile (ours + Compose/Media3 libraries') on sideloaded builds, where Play is not there to do it.
    implementation(libs.androidx.profileinstaller)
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
    implementation(libs.coil.svg)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.ui)
    implementation(libs.zxing.core)
}
