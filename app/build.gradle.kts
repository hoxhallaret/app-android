plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.hoxhallarettane.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.hoxhallarettane.app"
        // APK on the website: Android 6.0+. Google Play build: -PplayMinSdk=24 (Play automatic protection needs 24+)
        minSdk = (project.findProperty("playMinSdk") as String?)?.toInt() ?: 23
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1)   // grows with every build, so updates install
        versionName = "1.0"
    }

    // The upload key is added later from CI secrets (the owner creates the Play account first).
    signingConfigs {
        // fixed key for test APKs (app/test.keystore, made once by make-test-key.yml) — updates install over the old app
        create("test") {
            storeFile = file("test.keystore"); storeType = "pkcs12"
            storePassword = "android"; keyAlias = "test"; keyPassword = "android"
        }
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
        getByName("debug") { if (file("test.keystore").exists()) signingConfig = signingConfigs.getByName("test") }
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
