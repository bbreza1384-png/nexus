# بیلد و انتشار

## ساخت کلید (یک بار؛ نسخهٔ پشتیبان بگیرید)
    keytool -genkeypair -v -keystore release.jks -alias nexus -keyalg RSA -keysize 4096 -validity 10000

## انتشار با GitHub Actions
در Settings > Secrets and variables > Actions این‌ها را بسازید:
`NEXUS_KEYSTORE_BASE64` (خروجی `base64 -w0 release.jks`)، `NEXUS_KEYSTORE_PASSWORD`، `NEXUS_KEY_ALIAS`، `NEXUS_KEY_PASSWORD`.
سپس ورک‌فلوی **Release (signed APK + AAB)** را اجرا کنید.

## بیلد محلی (JDK 17، Android SDK 35، Gradle 8.9)
`libbox.aar` را در `app/libs/` بگذارید، متغیرهای `NEXUS_KEYSTORE` (مسیر کامل)، `NEXUS_KEYSTORE_PASSWORD`، `NEXUS_KEY_ALIAS`، `NEXUS_KEY_PASSWORD` را تنظیم کنید:

    gradle --no-daemon :core:test :app:assembleRelease :app:bundleRelease

بدون این متغیرها خروجی امضا نمی‌شود.

نسخهٔ libbox و sing-box را ثابت نگه دارید و SHA-256 آن را کنار هر انتشار ثبت کنید. قبل از هر انتشار `versionCode` را بالا ببرید.

## حذف فایل‌های تکراری ریشه (در ماژول‌ها استفاده نمی‌شوند)
    git rm DashboardScreen.kt ImportTests.kt JsonReader.kt LinkImport.kt NexusApp.kt NexusRoot.kt NexusVpnService.kt ProfileRepository.kt ProxyLinkParser.kt SecretBox.kt ServersScreen.kt Nexus.sq strings.xml "strings (1).xml"
