plugins {
 id("com.android.application")
 id("org.jetbrains.kotlin.android")
 id("org.jetbrains.kotlin.plugin.compose")
}
android {
 namespace = "com.switchnest.android"
 compileSdk = 35
 defaultConfig { applicationId = "com.switchnest.android"; minSdk = 29; targetSdk = 35; versionCode = 1012; versionName = "1.0.0-beta.13"; buildConfigField("String", "GIT_COMMIT", "\"${System.getenv("GITHUB_SHA")?.take(7) ?: "local"}\"") }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget = "17" }
 buildFeatures { compose = true; buildConfig = true }
}
dependencies {
 implementation("androidx.work:work-runtime-ktx:2.10.0")
 implementation("com.google.zxing:core:3.5.3")
    implementation("commons-net:commons-net:3.11.1")
 implementation("androidx.activity:activity-compose:1.10.1")
 implementation(platform("androidx.compose:compose-bom:2025.02.00"))
 implementation("androidx.compose.material3:material3")
 testImplementation("junit:junit:4.13.2")
}
