plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}
android {
    namespace = "com.naanstop.kriyanta"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.naanstop.kriyanta"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }
    buildTypes {
        // Debug talks to the dev server on this PC through USB (`adb reverse tcp:5173 tcp:5173`), so new server
        // tasks can be built without redeploying the public site. Release uses the deployed endpoint.
        debug { buildConfigField("String", "AI_ENDPOINT", "\"http://localhost:5173/api/ai\"") }
        // Release runs on its own (no laptop): hosted endpoint, R8, not debuggable. Signed with this PC's debug key on
        // purpose, so the Google Sheets OAuth client (registered with that SHA-1) keeps working on any phone.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("String", "AI_ENDPOINT", "\"https://kriyanta.vercel.app/api/ai\"")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.animation:animation")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.4")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")          // on-device OCR (bundled Latin model)
    implementation("com.google.android.gms:play-services-auth:21.2.0")  // AuthorizationClient for Google Sheets
    // On-device LLM (LiteRT-LM 0.20.1) is not added yet: its classes are Java 25 (class version 69), which AGP 8.7's D8
    // cannot dex. Needs a newer AGP before the DeviceAiPort can be written.
    testImplementation("junit:junit:4.13.2")
}
