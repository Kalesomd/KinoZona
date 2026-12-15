plugins {
    id("com.android.application")
}

val kinoVersionName = (System.getenv("KINO_VERSION_NAME") ?: "0.1.0")
    .trim()
    .removePrefix("v")
    .removePrefix("V")
    .ifBlank { "0.1.0" }
val kinoVersionCode = System.getenv("KINO_VERSION_CODE")?.toIntOrNull() ?: 1

android {
    namespace = "local.kino"
    compileSdk = 36

    defaultConfig {
        applicationId = "local.kino"
        minSdk = 28
        targetSdk = 36
        versionCode = kinoVersionCode
        versionName = kinoVersionName
    }

    signingConfigs {
        val storePath = System.getenv("KINO_KEYSTORE_PATH")
        if (!storePath.isNullOrBlank() && file(storePath).exists()) {
            create("release") {
                storeFile = file(storePath)
                storePassword = System.getenv("KINO_KEYSTORE_PASSWORD") ?: ""
                keyAlias = System.getenv("KINO_KEY_ALIAS") ?: ""
                keyPassword = System.getenv("KINO_KEY_PASSWORD") ?: ""
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013")
}
