plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    id("app.cash.sqldelight")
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
            // 1.db is the schema shipped in 0.5.0. Schema changes need a numbered .sqm migration.
            schemaOutputDirectory.set(file("src/main/sqldelight/databases"))
            verifyMigrations.set(true)
        }
    }
}

dependencies {
    api(libs.sqldelight.android.driver)
    api(libs.sqldelight.coroutines)
    testImplementation(libs.sqldelight.sqlite.driver)
    testImplementation(kotlin("test-junit"))
}
