plugins { id("com.android.application") }

android {
    namespace = "dev.local.densitytile"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.local.densitytile"
        minSdk = 34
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
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

// Accesses the WindowManager density API; the user must grant permission separately with ADB.
dependencies { implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.2") }
