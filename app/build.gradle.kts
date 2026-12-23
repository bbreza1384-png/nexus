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
        versionCode = 9
        versionName = "0.6.2"
        // libbox is built for arm64 only (see .github/workflows/libbox.yml)
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    // One permanent key, taken from CI secrets. Without it every CI run signs with a new key
    // and a new APK cannot be installed over the previous one.
    val keystore = System.getenv("NEXUS_KEYSTORE")?.takeIf { it.isNotBlank() }
    signingConfigs {
        if (keystore != null) {
            create("nexus") {
                storeFile = file(keystore)
                storePassword = System.getenv("NEXUS_KEYSTORE_PASSWORD")
                keyAlias = "nexus"
                keyPassword = System.getenv("NEXUS_KEYSTORE_PASSWORD")
            }
        }
    }
    buildTypes {
        debug {
            if (keystore != null) signingConfig = signingConfigs.getByName("nexus")
        }
        release {
            if (keystore != null) signingConfig = signingConfigs.getByName("nexus")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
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
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
}
