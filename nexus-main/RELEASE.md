# انتشار (قدم‌به‌قدم در GitHub)

## ۱. ورک‌فلو
تنها ورک‌فلوی سازنده و منتشرکننده‌ی APK، `.github/workflows/xray-apk.yml` است.

## ۲. حذف ورک‌فلوهای قدیمی
اگر در `.github/workflows` هنوز فایل ساخت APK دیگری مانده، آن را حذف کنید (باز کردن فایل → منوی ⋯ → Delete file)، چون می‌تواند APK بدون Xray را روی APK درست منتشر کند.

## ۳. بیلد آزمایشی و گرفتن هش
Actions → **Build APK with Xray** → Run workflow (تیک release خاموش). در Summary خط `libbox.aar SHA-256` را کپی کنید.
فایل `app/libbox.sha256` را ویرایش کنید، آن ۶۴ کاراکتر را در یک خط جدید بگذارید و commit کنید.

## ۴. ساخت کلید امضا (فقط یک بار)
روی کامپیوتر یا Termux (`pkg install openjdk-17`):

    keytool -genkeypair -keystore nexus.keystore -alias nexus -keyalg RSA -keysize 4096 -validity 10000
    base64 -w0 nexus.keystore > nexus.b64

فایل کلید و رمز را در دو جای امن نگه دارید. اگر گم شود، نسخه‌ی بعدی روی نسخه‌ی قبلی نصب نمی‌شود. **هرگز آن را داخل مخزن نگذارید.**

## ۵. ثبت Secretها
Settings → Secrets and variables → Actions → New repository secret:
`NEXUS_KEYSTORE_BASE64` (محتوای nexus.b64)، `NEXUS_KEYSTORE_PASSWORD`، `NEXUS_KEY_ALIAS` (= nexus)، `NEXUS_KEY_PASSWORD`.

## ۶. ساخت Release
Run workflow با تیک **release**. خروجی در Releases با تگ `v1.0.0-rc3` است.

**مهم:** پس از ثبت Secretها، APK آزمایشی هم با همین کلید امضا می‌شود. APK جدید روی نسخه‌ای که با کلید دیگری امضا شده نصب نمی‌شود. اول از سرورها خروجی (لینک) بگیرید و لینک اشتراک‌ها را ذخیره کنید، بعد حذف و نصب کنید.

## نسخه‌ی بعدی
`versionCode` را یکی زیاد کنید، `versionName` و `RELEASE_NOTES.md` را عوض کنید، و مرحله‌ی ۶ را اجرا کنید. سورس همان commit باید همراه APK در دسترس باشد (AGPL/GPL).
