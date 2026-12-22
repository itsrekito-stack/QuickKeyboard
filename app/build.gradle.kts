plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.quickkeyboard.ime"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.quickkeyboard.ime"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "0.1.5"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    signingConfigs {
        if (System.getenv("QK_KEYSTORE") != null) {
            create("stable") {
                storeFile = file(System.getenv("QK_KEYSTORE"))
                storePassword = System.getenv("QK_STORE_PASSWORD")
                keyAlias = System.getenv("QK_KEY_ALIAS")
                keyPassword = System.getenv("QK_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("stable")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging { jniLibs { useLegacyPackaging = false } }
    lint { abortOnError = true }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

