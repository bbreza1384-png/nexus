# بیلد

نیازها: JDK 17، Gradle 8.9، Android SDK 35، و NDK و Go برای Xray.

1. `libbox.aar`: ورک‌فلوی **Build libbox**، سپس انتشار آن با تگ `libbox-v1.14.7`.
2. APK: ورک‌فلوی **Build APK with Xray** (نسخه و commit ایکس‌ری در `native/xray/version.env` ثابت است).

محلی (بدون Xray): `libbox.aar` را در `app/libs/` بگذارید و اجرا کنید:

    ./gradlew :core:test :app:testDebugUnitTest :data:testDebugUnitTest :data:verifySqlDelightMigration :app:assembleDebug

بیلد Release بدون هش `libbox.aar` در `app/libbox.sha256` عمداً شکست می‌خورد.
