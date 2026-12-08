plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.goru.clients"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.goru.clients"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }
}
dependencies {
    implementation("androidx.webkit:webkit:1.17.1")
}
