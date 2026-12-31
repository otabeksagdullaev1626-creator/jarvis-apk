plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
val n = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
android {
    namespace = "uz.jarvis.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "uz.jarvis.app"
        minSdk = 30; targetSdk = 35
        versionCode = n; versionName = "$n"
        buildConfigField("String", "REPO", "\"${System.getenv("GITHUB_REPOSITORY") ?: ""}\"")
        ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures { buildConfig = true }
    androidResources { noCompress += "task" }
    signingConfigs { create("own") {
        storeFile = rootProject.file("key.jks")
        storePassword = System.getenv("KS_PASS"); keyPassword = System.getenv("KS_PASS"); keyAlias = "jarvis"
    } }
    buildTypes { release { signingConfig = signingConfigs.getByName("own") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = false }
}
dependencies {
    implementation("androidx.activity:activity:1.9.3")
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")
    implementation("com.google.guava:guava:33.3.1-android")
    implementation("com.google.mediapipe:tasks-vision:0.10.15")
}
