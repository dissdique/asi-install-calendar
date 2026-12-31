plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.dissdique.asiinstalls"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.dissdique.asiinstalls"
        minSdk = 26
        targetSdk = 34
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1-test$versionCode"
    }
    // Same key every build (kept by the workflow), so a new test build installs over the old one
    signingConfigs { getByName("debug") {
        val k = File(System.getProperty("user.home"), ".android/debug.keystore")
        if (k.exists()) { storeFile = k; storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android" }
    } }
    // Test builds: not debuggable, signed with the test key
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("debug") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = false }
}
