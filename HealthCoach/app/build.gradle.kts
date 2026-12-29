import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val lp = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun p(k: String, d: String = "") = lp.getProperty(k, d).trim()

android {
    namespace = "com.example.healthcoach"
    compileSdk = 35
    defaultConfig {
        // Optional product app id for signed builds: set HC_APP_ID (environment or local.properties).
        // The default stays com.example.healthcoach until a real brand id is chosen.
        val productAppId = (System.getenv("HC_APP_ID") ?: p("HC_APP_ID")).trim().ifBlank { "com.example.healthcoach" }
        applicationId = productAppId
        minSdk = 28
        targetSdk = 35
        // CI builds pass HC_VERSION_CODE (1000 + workflow run number), so every published APK has a
        // higher versionCode than local builds and than earlier CI builds (in-app update check).
        versionCode = System.getenv("HC_VERSION_CODE")?.trim()?.toIntOrNull() ?: 6
        // CI builds pass HC_VERSION_NAME (e.g. 1.5.<run>), so the in-app updater can show real version names.
        versionName = System.getenv("HC_VERSION_NAME")?.trim()?.takeIf { it.isNotBlank() } ?: "1.5"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Never embed the API key in the APK: the key is entered in the app and stored encrypted on the phone.
        buildConfigField("String", "AI_API_KEY", "\"\"")
        buildConfigField("String", "AI_BASE_URL", "\"${p("AI_BASE_URL", "https://generativelanguage.googleapis.com/v1beta/openai")}\"")
        buildConfigField("String", "AI_MODEL", "\"${p("AI_MODEL", "gemini-2.5-flash")}\"")
        // App shortcuts need the real application id even when HC_APP_ID overrides it.
        resValue("string", "shortcut_target_package", "\"$productAppId\"")
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    testOptions { unitTests.isIncludeAndroidResources = true }

    // Release signing: set HC_KEYSTORE, HC_KEYSTORE_PASSWORD, HC_KEY_ALIAS, HC_KEY_PASSWORD
    // (never commit the keystore). Without them a release build stays unsigned.
    val ksPath = System.getenv("HC_KEYSTORE").orEmpty()
    // Shared debug signing (CI / phone updates): HC_DEBUG_KEYSTORE points to the same debug keystore
    // that signed the installed app, so a new debug APK installs as an update and keeps data + AI key.
    // Defaults match Android Studio's debug keystore (alias androiddebugkey, password android).
    val dbgKsPath = System.getenv("HC_DEBUG_KEYSTORE").orEmpty()
    signingConfigs {
        if (ksPath.isNotBlank()) create("release") {
            storeFile = file(ksPath)
            storePassword = System.getenv("HC_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("HC_KEY_ALIAS")
            keyPassword = System.getenv("HC_KEY_PASSWORD")
        }
        if (dbgKsPath.isNotBlank()) create("sharedDebug") {
            storeFile = file(dbgKsPath)
            storePassword = System.getenv("HC_DEBUG_KEYSTORE_PASSWORD") ?: "android"
            keyAlias = System.getenv("HC_DEBUG_KEY_ALIAS") ?: "androiddebugkey"
            keyPassword = System.getenv("HC_DEBUG_KEY_PASSWORD") ?: "android"
        }
    }
    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.findByName("sharedDebug") ?: signingConfigs.getByName("debug")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }
}

// Room schema export: app/schemas/<version>.json (checked in, used for migration checks).
ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    // SAF folder access for backups that survive a phone change (user-chosen folder / cloud drive)
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.health.connect:connect-client:1.1.0-alpha10")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // PDF text extraction for files attached to the AI chat
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    // Home-screen widget (Glance)
    implementation("androidx.glance:glance-appwidget:1.1.1")
    // Barcode scanner: CameraX + ML Kit (bundled model, works without Google Play services)
    implementation("androidx.camera:camera-core:1.4.1")
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")
    // CameraX returns Guava ListenableFuture; keep it on the compile classpath (already present at runtime).
    implementation("com.google.guava:guava:31.1-android")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")

    // JVM unit tests (Robolectric for Android resources, Room and SQLite)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.room:room-testing:2.6.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")

    // On-device / emulator smoke tests (androidTest). They compile in CI; run them on a device or emulator.
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
