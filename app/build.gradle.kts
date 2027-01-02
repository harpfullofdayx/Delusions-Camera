plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.delusions.camera"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.delusions.camera"
        minSdk = 26
        targetSdk = 35
        versionCode = 82
        versionName = "0.26.0"

        // Experimental distribution: ship only ARM64 (arm64-v8a); CI audits the ARM64-only segmentation and Face Mesh payload for v0.25.8 after ML Kit Kotlin accessor fixes and temporary Face Mesh compatibility rollback.
        ndk {
            abiFilters += setOf("arm64-v8a")
        }
    }

    signingConfigs {
        create("persistent") {
            val keystorePath = System.getenv("DELUSIONS_KEYSTORE_PATH")
            val storePasswordValue = System.getenv("DELUSIONS_STORE_PASSWORD")
            val keyAliasValue = System.getenv("DELUSIONS_KEY_ALIAS")
            val keyPasswordValue = System.getenv("DELUSIONS_KEY_PASSWORD")
            if (!keystorePath.isNullOrBlank() && !storePasswordValue.isNullOrBlank() &&
                !keyAliasValue.isNullOrBlank() && !keyPasswordValue.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = storePasswordValue
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
            }
        }
    }
    buildTypes {
        getByName("debug") {
            val persistentKeyConfigured = listOf(
                "DELUSIONS_KEYSTORE_PATH", "DELUSIONS_STORE_PASSWORD",
                "DELUSIONS_KEY_ALIAS", "DELUSIONS_KEY_PASSWORD"
            ).all { !System.getenv(it).isNullOrBlank() }
            if (persistentKeyConfigured) signingConfig = signingConfigs.getByName("persistent")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val camerax = "1.4.2"
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.heifwriter:heifwriter:1.1.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-livedata:2.8.7")
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("androidx.camera:camera-video:$camerax")
    implementation("com.google.mlkit:segmentation-selfie:16.0.0-beta6")
    implementation("com.google.mlkit:face-mesh-detection:16.0.0-beta1")
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
