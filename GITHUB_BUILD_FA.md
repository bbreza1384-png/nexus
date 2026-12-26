# راهنمای اعمال نسخه و ساخت APK در GitHub

این پروژه از قبل دو Workflow برای اعمال ZIP و ساخت APK دارد؛ لازم نیست کدها را دستی در GitHub جایگزین کنی.

## روش سریع (پیشنهادی)

1. فایل `NEXUS-home-redesign-complete.zip` را دانلود کن.
2. وارد مخزن NEXUS در GitHub شو و در صفحه اصلی مخزن، **Add file → Upload files** را بزن.
3. خود فایل ZIP را در ریشه مخزن آپلود کن و با **Commit changes** ثبتش کن. ZIP را داخل پوشه‌ای مثل `app/` نگذار.
4. به تب **Actions** برو و Workflow با نام **Apply zip and build** را باز کن.
5. روی **Run workflow** بزن. در ورودی `zip` نام دقیق فایل را بنویس: `NEXUS-home-redesign-complete.zip`
6. اجرای Workflow فایل‌ها را در ریشه مخزن استخراج و Commit می‌کند و سپس Workflow ساخت APK را خودکار اجرا می‌کند.
7. در Actions اجرای **Build APK with Xray** را باز کن و منتظر سبز شدن مراحل بمان.
8. پس از موفقیت، به صفحه **Releases** مخزن برو و Release با برچسب `latest-apk` را باز کن. فایل `nexus-latest.apk` همان APK خروجی است.

## اگر ساخت APK به‌خاطر libbox متوقف شد

Workflow ساخت APK، فایل `libbox.aar` را از Release با برچسب `libbox-v1.14.7` می‌گیرد. اگر این Release در مخزنت وجود ندارد:

1. در **Actions**، Workflow با نام **Build libbox v4** را اجرا کن و مقدار پیش‌فرض `v1.14.7` را تغییر نده.
2. پس از موفقیت، Workflow با نام **Publish libbox and API** را اجرا کن تا خروجی به Release موردنیاز منتشر شود.
3. دوباره Workflow **Build APK with Xray** را اجرا کن.

## ساخت نسخه Release امضاشده

برای نصب به‌روزرسانی روی نسخه قبلی، باید همیشه از همان کلید امضا استفاده شود. در مخزن، از مسیر **Settings → Secrets and variables → Actions** این چهار Secret را بساز:

- `NEXUS_KEYSTORE_BASE64`: محتوای فایل keystore به‌شکل Base64
- `NEXUS_KEYSTORE_PASSWORD`: رمز keystore
- `NEXUS_KEY_ALIAS`: نام alias
- `NEXUS_KEY_PASSWORD`: رمز کلید

سپس در Workflow **Build APK with Xray**، هنگام **Run workflow** گزینه `release` را فعال کن. بدون این Secretها فقط APK آزمایشی ساخته می‌شود؛ آن APK برای انتشار عمومی مناسب نیست و ممکن است روی نسخه نصب‌شده قبلی به‌عنوان به‌روزرسانی نصب نشود.

## اگر Workflowها دیده نمی‌شوند

- مطمئن شو پوشه `.github/workflows` در ریشه مخزن وجود دارد.
- در **Settings → Actions → General** اجرای Actions را فعال کن.
- اگر انتشار Release با خطای دسترسی روبه‌رو شد، در **Workflow permissions** اجازه نوشتن محتوا (Read and write permissions) را فعال کن.

## نکته‌های مهم

- این پروژه در تنظیمات فعلی فقط برای Android با معماری `arm64-v8a` بسته‌بندی می‌شود.
- Workflow ساخت APK تست‌های خودکار، ساخت کتابخانه بومی Xray و بررسی ساختار APK را هم اجرا می‌کند.
- موفقیت GitHub Actions جای تست روی گوشی واقعی را نمی‌گیرد؛ پس از نصب، اتصال، قطع اتصال، تغییر سرور، مصرف ترافیک و قطع/وصل اینترنت را روی دستگاه بررسی کن.
