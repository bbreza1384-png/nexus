# NEXUS — وضعیت پیشرفت Import/Parser

- [x] فاز ۱: بررسی سورس → `NEXUS_IMPORT_AUDIT.md`
- [x] فاز ۲: زیرساخت Parser مرکزی → `docs/architecture/parsers.md`
- [x] فاز ۳: TUIC، WireGuard، Hysteria 1، AnyTLS
- [ ] فاز ۴: پروتکل‌های تکمیلی
- [ ] فاز ۵: فرمت‌ها، Subscription و QR
- [ ] فاز ۶: یکپارچه‌سازی و گزارش نهایی

## انجام‌شده در فاز ۲
- مدل `NexusProfile`، ذخیره‌سازی `StoredProfile`، رابط `LinkParser` و Parser جدا برای هر پروتکل.
- تشخیص خودکار فرمت (`FormatDetector`) و ورودی واحد `ImportReader`.
- پشتیبانی Builder از `detour` و `endpoint` (هنوز Parser ای از آن‌ها استفاده نمی‌کند).
- نمایش هشدارهای Import در برنامه.

## انجام‌شده در فاز ۳
- `tuic://` (فقط v5)، `hysteria://` (فقط udp)، `anytls://`، `wireguard://` و `wg://`، فایل `.conf` وایرگارد.
- خروجی لینک برای هر چهار پروتکل (وایرگارد چند-peer لینک ندارد).
- پروتکل‌های UDP از تست TCP کنار گذاشته می‌شوند (`Protocols`).

## محدودیت‌ها
- Hysteria 1 بدون `upmbps` و `downmbps` رد می‌شود (موتور بدون آن‌ها اجرا نمی‌شود).
- AmneziaWG، TUIC v4 و Hysteria faketcp / wechat-video پشتیبانی نمی‌شوند.
- DNS و ListenPort فایل وایرگارد اعمال نمی‌شوند (هشدار داده می‌شود).

## بررسی‌ها
- `core` و کد تست‌ها کامپایل شدند؛ تستی اجرا نشد. اتصال هیچ پروتکلی آزمایش نشده است.
- فایل‌های UI و `AutoConnector` کامپایل نشده‌اند.
