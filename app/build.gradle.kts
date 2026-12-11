import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

fun resolveLocalConfigValue(envName: String, propName: String): String {
    val envVal = System.getenv(envName)?.trim().orEmpty()
    if (envVal.isNotEmpty()) return envVal

    val candidates = listOf(
        rootProject.file("jamendo.properties"),
        rootProject.file("youtube.properties"),
        rootProject.file("local.properties"),
    )
    for (file in candidates) {
        if (file.exists()) {
            val props = Properties()
            file.inputStream().use { props.load(it) }
            val propVal = props.getProperty(propName)?.trim().orEmpty()
            if (propVal.isNotEmpty()) return propVal
        }
    }
    return ""
}

android {
    namespace = "com.loopharbor.music"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.loopharbor.music"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val jamendoClientId = resolveLocalConfigValue("JAMENDO_CLIENT_ID", "jamendo.clientId")
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
        buildConfigField("String", "JAMENDO_CLIENT_ID", "\"$jamendoClientId\"")

        val youtubeApiKey = resolveLocalConfigValue("YOUTUBE_API_KEY", "youtube.apiKey")
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
        buildConfigField("String", "YOUTUBE_API_KEY", "\"$youtubeApiKey\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.datasource)
    implementation(libs.androidx.media3.database)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.guava)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.coil.compose)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.org.json)

    debugImplementation(libs.androidx.compose.ui.tooling)
}

if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}
