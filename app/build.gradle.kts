import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.ksp)
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

val envProps = Properties().apply {
    val file = rootProject.file(".env")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

val youtubeApiKey: String = (
    System.getenv("YOUTUBE_API_KEY")?.takeIf { it.isNotBlank() }
        ?: localProps.getProperty("YOUTUBE_API_KEY")?.takeIf { it.isNotBlank() }
        ?: envProps.getProperty("YOUTUBE_API_KEY")?.takeIf { it.isNotBlank() }
        ?: ""
).trim().trim('"')

val jamendoClientId: String = (
    System.getenv("JAMENDO_CLIENT_ID")?.takeIf { it.isNotBlank() }
        ?: localProps.getProperty("JAMENDO_CLIENT_ID")?.takeIf { it.isNotBlank() }
        ?: envProps.getProperty("JAMENDO_CLIENT_ID")?.takeIf { it.isNotBlank() }
        ?: ""
).trim().trim('"')

val audiusAppName: String = (
    System.getenv("AUDIUS_APP_NAME")?.takeIf { it.isNotBlank() }
        ?: localProps.getProperty("AUDIUS_APP_NAME")?.takeIf { it.isNotBlank() }
        ?: envProps.getProperty("AUDIUS_APP_NAME")?.takeIf { it.isNotBlank() }
        ?: "ReSicMusicPlayer"
).trim().trim('"')

android {
    namespace = "com.resic.music"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.resic.whfaeh"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "YOUTUBE_API_KEY", "\"$youtubeApiKey\"")
        buildConfigField("String", "JAMENDO_CLIENT_ID", "\"$jamendoClientId\"")
        buildConfigField("String", "AUDIUS_APP_NAME", "\"$audiusAppName\"")
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank() && file(keystorePath).exists()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val keystorePath = System.getenv("KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank() && file(keystorePath).exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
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
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.coil.compose)

    implementation(libs.retrofit)
    implementation(libs.retrofit.gson)
    implementation(libs.okhttp.logging)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.guava)

    testImplementation(libs.junit)
    debugImplementation(libs.androidx.ui.tooling)
}
