plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
val n = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
android {
    namespace = "uz.jarvis.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "uz.jarvis.app"
        minSdk = 28; targetSdk = 35
        versionCode = n; versionName = "$n"
        buildConfigField("String", "REPO", "\"${System.getenv("GITHUB_REPOSITORY") ?: ""}\"")
    }
    buildFeatures { buildConfig = true }
    signingConfigs { create("own") {
        storeFile = rootProject.file("key.jks")
        storePassword = System.getenv("KS_PASS"); keyPassword = System.getenv("KS_PASS"); keyAlias = "jarvis"
    } }
    buildTypes { release { signingConfig = signingConfigs.getByName("own") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = false }
}
