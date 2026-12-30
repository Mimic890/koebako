plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// VERSION comes from the git tag in CI; a local build is 0.1.0.
val appVersion = (System.getenv("VERSION") ?: "0.1.0").removePrefix("v")
val ver = appVersion.split(".").map { it.toIntOrNull() ?: 0 } + listOf(0, 0, 0)
val appVersionCode = ver[0] * 10000 + ver[1] * 100 + ver[2]

android {
    namespace = "dev.mimic.koebako"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.mimic.koebako"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersion
    }

    signingConfigs {
        // A public key for a personal app: releases must have the same signature, or Obtainium can't update.
        create("release") {
            storeFile = file("koebako.jks")
            storePassword = "koebako"
            keyAlias = "koebako"
            keyPassword = "koebako"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
