plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.watchdog.blockp"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.watchdog.blockp"
        minSdk = 26
        targetSdk = 34
        val runNum = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = runNum
        versionName = "1.0.$runNum"
    }

    signingConfigs {
        create("permanent") {
            storeFile = file("watchdog.keystore")
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "watchdog123"
            keyAlias = System.getenv("KEY_ALIAS") ?: "watchdog"
            keyPassword = System.getenv("KEY_PASSWORD") ?: "watchdog123"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("permanent")
        }
        release {
            signingConfig = signingConfigs.getByName("permanent")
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
}
