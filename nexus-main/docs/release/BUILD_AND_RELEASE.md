# بیلد و انتشار

## ساخت کلید (یک بار؛ نسخهٔ پشتیبان بگیرید)
    keytool -genkeypair -v -keystore release.jks -alias nexus -keyalg RSA -keysize 4096 -validity 10000

## انتشار با GitHub Actions
در Settings > Secrets and variables > Actions این‌ها را بسازید:
`NEXUS_KEYSTORE_BASE64` (خروجی `base64 -w0 release.jks`)، `NEXUS_KEYSTORE_PASSWORD`، `NEXUS_KEY_ALIAS`، `NEXUS_KEY_PASSWORD`.
کلید باید همان کلید امضای نسخه‌های قبلی باشد. سپس ورک‌فلوی **Release (signed APK + AAB)** را روی شاخهٔ پیش‌فرض اجرا کنید.

## پین کردن libbox (الزامی برای Release)
در لاگ مرحلهٔ «Fetch libbox AAR» در Android CI مقدار SHA-256 چاپ می‌شود. آن را در یک خط از `app/libbox.sha256` بنویسید.
اگر AAR را دوباره ساختید، پین را هم به‌روز کنید.

## بیلد محلی (JDK 17، Android SDK 35)
`libbox.aar` را در `app/libs/` بگذارید. برای امضا متغیرهای `NEXUS_KEYSTORE` (مسیر کامل)، `NEXUS_KEYSTORE_PASSWORD`،
`NEXUS_KEY_ALIAS`، `NEXUS_KEY_PASSWORD` را تنظیم کنید (بدون آن‌ها خروجی امضا نمی‌شود):

    ./gradlew :core:test :data:verifySqlDelightMigration :app:assembleRelease :app:bundleRelease

قبل از هر انتشار `versionCode` را بالا ببرید.

## تغییر اسکیمای دیتابیس
فایل `databases/1.db` اسکیمای نسخهٔ 0.5.0 است و نباید تغییر کند. هر تغییر در جدول‌ها یک فایل `.sqm` (مثلاً `1.sqm`) لازم دارد.
