# NEXUS — گزارش فاز 6 (تثبیت Xray و ساخت)

## Xray
`v26.12.22` — commit `cb0b20ee851d7fd68a903756b0c6ae3cd6486349` (منبع واحد: `native/xray/version.env`)

## ماژول‌های Go
پروژه `go.mod` جدا ندارد. پوشش داخل درخت سورس Xray ساخته می‌شود و از `go.mod`/`go.sum` همان commit استفاده می‌کند
(`-mod=readonly`؛ بدون `go get`).

## خطاها و اصلاحات
- `features/stats` در این نسخه حذف شده (PR 7612) → import برداشته شد.
- Apply ZIP نسخهٔ بدون Xray را منتشر می‌کرد → حالا فقط اعمال می‌کند و workflow اصلی را اجرا می‌کند.
- توقف حین اتصال می‌توانست binding را رها کند → اصلاح شد.

## فایل‌ها
`native/xray/version.env`، `XrayEngine.kt`، `.github/workflows/{xray-apk,applyzip}.yml`

## نتیجهٔ تست‌ها
| تست | نتیجه |
|---|---|
| ساخت اپ با Xray (نسخهٔ قبلی workflow) | PASS، طبق اعلام کاربر؛ لاگ بررسی نشده |
| بررسی‌های ۱ تا ۹ در workflow جدید | NOT RUN |
| دستگاه اندرویدی | NOT RUN |

## باقی‌مانده
- آمار ترافیک Xray. خروجی مرحلهٔ ۱ (Stats API) برای برگرداندن آن لازم است.
- ورود XHTTP و JSON ایکس‌ری؛ تست خودکار adapter؛ اندازه‌گیری حافظه، CPU و باتری.
- تست دستگاه: اتصال، DNS، تعویض موتور، کشتن `:xray` (باید مسدود بماند)، Always-on و Lockdown.
