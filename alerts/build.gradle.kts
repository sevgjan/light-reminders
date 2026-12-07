// Sideload-only full-screen alerts and exact alarms for Reminders: a full-screen-intent notification
// plus a direct activity start, waking the screen and showing a LightOS-style alert screen. Light's SDK
// has no full-screen option and forbids USE_FULL_SCREEN_INTENT, activities and Android contexts, so this
// lives outside the tool module, and the tool itself never references it: a sideload build swaps the
// tool's no-op FullScreen stub for bridge/FullScreen.kt. See "Sideload build" in the README.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.sevgjan.alerts"
    compileSdk = rootProject.ext["compileSdk"] as Int
    defaultConfig {
        minSdk = rootProject.ext["minSdk"] as Int
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(rootProject.ext["jvmTarget"] as String)
        targetCompatibility = JavaVersion.toVersion(rootProject.ext["jvmTarget"] as String)
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.fromTarget(rootProject.ext["jvmTarget"] as String))
    }
}

dependencies {
    implementation(project(":sdk:client"))
    implementation(project(":sdk:ui"))
    implementation(libs.compose.activity)
}
