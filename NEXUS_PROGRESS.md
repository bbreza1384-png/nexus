# NEXUS — وضعیت پیشرفت Import/Parser

- [x] فاز ۱: بررسی سورس → `NEXUS_IMPORT_AUDIT.md`
- [x] فاز ۲: زیرساخت Parser مرکزی → `docs/architecture/parsers.md`
- [ ] فاز ۳: TUIC، WireGuard، Hysteria 1، AnyTLS (منتظر دستور)
- [ ] فاز ۴: پروتکل‌های تکمیلی
- [ ] فاز ۵: فرمت‌ها، Subscription و QR
- [ ] فاز ۶: یکپارچه‌سازی و گزارش نهایی

## انجام‌شده در فاز ۲
- مدل `NexusProfile`، ذخیره‌سازی `StoredProfile`، رابط `LinkParser` و Parser جدا برای هر پروتکل.
- تشخیص خودکار فرمت (`FormatDetector`) و ورودی واحد `ImportReader`.
- پشتیبانی Builder از `detour` و `endpoint` (هنوز Parser ای از آن‌ها استفاده نمی‌کند).
- نمایش هشدارهای Import در برنامه.

## برای فاز ۳
- `ServerDoctor`، `AutoConnector` و خروجی لینک برای endpoint (WireGuard) که `server` در outbound ندارد.
- اضافه‌کردن پروتکل‌های UDP جدید به استثناهای تست TCP.

## بررسی‌ها
- `core` و تست‌هایش با Kotlin 2.0.21 کامپایل شدند؛ تست‌ها اجرا نشدند.
- `ProfileRepository` و `SubscriptionRepository` با جایگزین‌های ساده Android بررسی نوع شدند.
- فایل‌های UI کامپایل نشده‌اند. APK ساخته نشده است.
