plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.studio.draw"
    compileSdk = 35
    defaultConfig { applicationId = "com.moddingstudio.app"; minSdk = 29; targetSdk = 35; versionCode = 24; versionName = "0.21.1" }
    val key = rootProject.file("debug.keystore")
    if (key.exists()) signingConfigs.getByName("debug") {
        storeFile = key; storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android"
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.google.zxing:core:3.5.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
}
