plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.tefaalexandria.qwenchat"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.tefaalexandria.qwenchat"
        minSdk = 24
        targetSdk = 34
        versionCode = 10
        versionName = "1.0.9"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    kotlinOptions {
        jvmTarget = "1.8"
    }
}

// The app uses no third-party libraries on purpose: plain framework APIs only.
