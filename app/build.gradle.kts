plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing is opt in. The key never lives in this repository: point
// KEYSTORE_PATH at your own .jks and pass the passwords through the
// environment, exactly as described in the README.
val keystorePath: String? = System.getenv("KEYSTORE_PATH")
val storePasswordValue: String? = System.getenv("STORE_PASSWORD")
val keyPasswordValue: String? = System.getenv("KEY_PASSWORD")
val keyAliasValue: String = System.getenv("KEY_ALIAS") ?: "roomsweep"
val canSignRelease: Boolean = keystorePath?.let { path ->
    !storePasswordValue.isNullOrBlank() &&
        !keyPasswordValue.isNullOrBlank() &&
        file(path).exists()
} ?: false

android {
    namespace = "com.rookjpg.roomsweep"
    compileSdk { version = release(36) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "com.rookjpg.roomsweep"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        if (canSignRelease) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = storePasswordValue
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (canSignRelease) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.camera:camera-core:1.5.0")
    implementation("androidx.camera:camera-camera2:1.5.0")
    implementation("androidx.camera:camera-lifecycle:1.5.0")
    implementation("androidx.camera:camera-view:1.5.0")

    testImplementation("junit:junit:4.13.2")
}
