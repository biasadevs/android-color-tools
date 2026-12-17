plugins { id("com.android.application") }

android {
    namespace = "dev.quietshade.app"
    compileSdk = 37
    defaultConfig {
        // ColorOS's custom-DND-policy exception requires this exact ID.
        applicationId = "android.app.stubs"
        minSdk = 29
        targetSdk = 36
        versionCode = 5
        versionName = "0.5"
    }
    sourceSets {
        getByName("main") {
            manifest.srcFile("app/src/main/AndroidManifest.xml")
            java.setSrcDirs(listOf("app/src/main/java"))
            res.setSrcDirs(listOf("app/src/main/res"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}
