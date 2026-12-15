plugins { id("com.android.application") }

android {
    namespace = "dev.local.batteryview"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.local.batteryview"
        minSdk = 35
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug") // personal sideload only
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

// No runtime dependencies on purpose: only the Android framework and the Kotlin stdlib.
dependencies { testImplementation("junit:junit:4.13.2") }
