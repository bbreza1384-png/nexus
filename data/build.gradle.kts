plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.sqldelight)
}

android {
    namespace = "app.nexusvpn.data"
    compileSdk = 35
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

sqldelight {
    databases {
        create("NexusDatabase") {
            packageName.set("app.nexusvpn.data.db")
        }
    }
}

dependencies {
    api(libs.sqldelight.android.driver)
    api(libs.sqldelight.coroutines)
}
