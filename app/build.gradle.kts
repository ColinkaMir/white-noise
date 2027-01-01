import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing comes from a file outside the repo; without it the release APK is unsigned.
val signing = Properties().apply {
    System.getenv("SIGNING_PROPERTIES")?.let { file(it) }?.takeIf { it.exists() }?.inputStream()?.use(::load)
}

android {
    namespace = "io.github.colinkamir.whitenoise"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "io.github.colinkamir.whitenoise"
        minSdk = 29
        targetSdk = 35
        versionCode = 13
        versionName = "1.6.2"
    }

    androidResources { generateLocaleConfig = true }

    signingConfigs {
        if (!signing.isEmpty) create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
