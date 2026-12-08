plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.technote.governor.step01"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.technote.governor.step01"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "0.4.0-control"

        // The bundled OCR pipeline ships a large native library per ABI. Real
        // phones (LG V50, Galaxy S25/S26) are arm64; 32-bit arm is kept for older
        // devices. x86/x86_64 emulator copies would add ~22 MB for nothing.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    // v0.3 offline Korean OCR. The *bundled* artifact carries the recognition
    // models as APK assets (verified inside text-recognition-korean-16.0.1.aar),
    // so it works with no network and needs no INTERNET permission.
    implementation("com.google.mlkit:text-recognition-korean:16.0.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")

    // v0.4 JVM unit tests for the control parser / matcher / financial policy.
    testImplementation("junit:junit:4.13.2")
}
