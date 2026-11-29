plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.hoxhallarettane.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.hoxhallarettane.app"
        minSdk = 23   // Android 6.0+: almost every Android phone still in use
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    // The upload key is added later from CI secrets (the owner creates the Play account first).
    signingConfigs {
        create("upload") {
            val ks = System.getenv("UPLOAD_KEYSTORE")
            if (ks != null && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("UPLOAD_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("UPLOAD_KEY_ALIAS")
                keyPassword = System.getenv("UPLOAD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val up = signingConfigs.getByName("upload")
            if (up.storeFile != null) signingConfig = up
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    androidResources { noCompress += listOf("woff", "webp", "json", "js") }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
}
