plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.apkstudio.builder"
    compileSdk = 35
    useLibrary("android.test.runner")
    useLibrary("android.test.base")
    defaultConfig { applicationId = "com.apkstudio.builder"; minSdk = 26; targetSdk = 35; versionCode = 1; versionName = "1.0.0"; testInstrumentationRunner = "android.test.InstrumentationTestRunner" }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.webkit:webkit:1.12.1")
}

val stageRuntime by tasks.registering(Copy::class) {
    dependsOn(":shell:assembleRelease")
    from(project(":shell").layout.buildDirectory.file("outputs/apk/release/shell-release-unsigned.apk"))
    rename { "runtime.apk" }
    into(layout.buildDirectory.dir("generated/runtimeAssets"))
}
android.sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/runtimeAssets"))
tasks.named("preBuild").configure { dependsOn(stageRuntime) }

dependencies {
    implementation("com.android.tools.build:apksig:8.7.3")
}
