plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.nexusvpn"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.nexusvpn.client"
        minSdk = 24
        targetSdk = 35
        versionCode = 14
        versionName = "1.0.0-rc7"
        // libbox is built for arm64 only (see .github/workflows/libbox3.yml)
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    // Release signing comes from the environment; no key is stored in the repository.
    val keystore = System.getenv("NEXUS_KEYSTORE")
    signingConfigs {
        if (!keystore.isNullOrBlank()) create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("NEXUS_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("NEXUS_KEY_ALIAS")
            keyPassword = System.getenv("NEXUS_KEY_PASSWORD")
        }
    }
    buildTypes {
        // The same stable key, when CI provides it, so every published APK updates the one before it.
        debug {
            // Compose runs far slower in a debuggable app.
            isDebuggable = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures { buildConfig = true }
    defaultConfig {
        // The library is built by CI and is not in the repository. Without it Xray shows as unavailable.
        val xray = file("src/main/jniLibs/arm64-v8a/libnexusxray.so").isFile
        buildConfigField("boolean", "XRAY_INCLUDED", xray.toString())
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint {
        // Report-only until the first CI lint report has been triaged.
        abortOnError = false
        htmlReport = true
        xmlReport = true
    }
}

dependencies {
    implementation(files("libs/libbox.aar"))
    implementation(project(":core"))
    implementation(project(":data"))
    implementation(project(":design"))
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.koin.android)
    implementation(libs.koin.compose)
    implementation(libs.zxing.android.embedded)
    testImplementation(kotlin("test-junit"))
}

apply(from = rootProject.file("gradle/verify-libbox.gradle.kts"))
