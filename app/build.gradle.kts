plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.twintake.camera"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.twintake.camera"
        minSdk = 29
        targetSdk = 35
        versionCode = 3
        versionName = "1.2.0"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        // Reproducible release signing so CI and every stable release use the SAME key (users can
        // upgrade in place). This is a project demo key committed for build reproducibility; replace it
        // with a private production keystore (via CI secrets) before publishing to a store.
        create("release") {
            storeFile = rootProject.file("keystore/twintake-release.keystore")
            storePassword = "twintake-release"
            keyAlias = "twintake"
            keyPassword = "twintake-release"
        }
    }

    buildTypes {
        release {
            // v1.0.0 stable: keep minification OFF so the release APK is byte-for-byte the verified
            // code (no R8 stripping surprises on-device). Re-enable once a minified build is
            // device-verified. Signed with the release key, non-debuggable, id com.twintake.camera.
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    // Genuine software HEIF still encoding (HEVC encoder). The only way to write real HEIC on Android
    // (Bitmap.compress has no HEIC). Used reflectively in HeifEncoder so the framework compiles against
    // the platform stub locally; resolved from Google Maven on CI.
    implementation("androidx.heifwriter:heifwriter:1.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation(composeBom)
}
