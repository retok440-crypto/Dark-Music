plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.chaquo.python")
}

val releaseStoreFile = System.getenv("DM_KEYSTORE_PATH")
val releaseStorePassword = System.getenv("DM_KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("DM_KEY_ALIAS")
val releaseKeyPassword = System.getenv("DM_KEY_PASSWORD")

android {
    namespace = "com.darkmusic.downloader"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.darkmusic.downloader"
        minSdk = 24
        targetSdk = 35
        versionCode = 2
        versionName = "1.0.1"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    signingConfigs {
        if (!releaseStoreFile.isNullOrBlank() &&
            !releaseStorePassword.isNullOrBlank() &&
            !releaseKeyAlias.isNullOrBlank() &&
            !releaseKeyPassword.isNullOrBlank()) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            if (signingConfigs.findByName("release") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9")
}
chaquopy {
    defaultConfig {
        version = "3.11"
        pip { install("yt-dlp") }
    }
}
