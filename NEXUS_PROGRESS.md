# NEXUS — وضعیت پیشرفت Import/Parser

- [x] فاز ۱: بررسی سورس → `NEXUS_IMPORT_AUDIT.md`
- [x] فاز ۲: زیرساخت Parser مرکزی → `docs/architecture/parsers.md`
- [x] فاز ۳: TUIC، WireGuard، Hysteria 1، AnyTLS
- [x] فاز ۴: پروتکل‌های تکمیلی
- [x] فاز ۵: فرمت‌ها، Subscription و QR
- [x] فاز ۶: یکپارچه‌سازی و `NEXUS_IMPORT_FINAL_REPORT.md`

## انجام‌شده در فاز ۲
- مدل `NexusProfile`، ذخیره‌سازی `StoredProfile`، رابط `LinkParser` و Parser جدا برای هر پروتکل.
- تشخیص خودکار فرمت (`FormatDetector`) و ورودی واحد `ImportReader`.
- پشتیبانی Builder از `detour` و `endpoint` (هنوز Parser ای از آن‌ها استفاده نمی‌کند).
- نمایش هشدارهای Import در برنامه.

## انجام‌شده در فاز ۳
- `tuic://` (فقط v5)، `hysteria://` (فقط udp)، `anytls://`، `wireguard://` و `wg://`، فایل `.conf` وایرگارد.
- خروجی لینک برای هر چهار پروتکل (وایرگارد چند-peer لینک ندارد).
- پروتکل‌های UDP از تست TCP کنار گذاشته می‌شوند (`Protocols`).

## انجام‌شده در فاز ۴
- پروکسی `http://` و `https://`، `ssh://`، ShadowTLS همراه Shadowsocks (با `detour`) و خروجی لینک آن‌ها.
- `ssr://` فقط حالت `origin` + `plain` (به‌صورت Shadowsocks).
- Brook، KCP، XHTTP و SSR واقعی با پیام روشن رد می‌شوند.
- لینک و کلید SSH در پیام‌های خطا پنهان می‌شود (`Redactor`).
- فایل‌های جدید: `HttpProxyParser`، `SshParser`، `ShadowTls`، `SsrParser`، `UnsupportedParser`.

## انجام‌شده در فاز ۵
- Clash/Meta، Xray JSON، Surge، Quantumult X، لینک‌های Shadowrocket و VMess به شکل URI.
- اشتراک با همه فرمت‌های بالا، و خواندن QR از تصویر.
- سقف فایل ورودی ۴ مگابایت.
- فقط سرورها وارد می‌شوند، نه قوانین و گروه‌ها و DNS.

## محدودیت‌ها
- Hysteria 1 بدون `upmbps` و `downmbps` رد می‌شود (موتور بدون آن‌ها اجرا نمی‌شود).
- AmneziaWG، TUIC v4 و Hysteria faketcp / wechat-video پشتیبانی نمی‌شوند.
- DNS و ListenPort فایل وایرگارد اعمال نمی‌شوند (هشدار داده می‌شود).

- HTTP و SSH و ShadowTLS (بدون `uot`) فقط TCP هستند.
- پروکسی HTTP با مسیر (path) یا هدر سفارشی از لینک وارد نمی‌شود.

## بررسی‌ها
- فاز ۴: پکیج `config`، `Logging` و کد تست‌های config کامپایل شدند؛ تستی اجرا نشد.
- `core` و کد تست‌ها کامپایل شدند؛ تستی اجرا نشد. اتصال هیچ پروتکلی آزمایش نشده است.
- فایل‌های UI و `AutoConnector` کامپایل نشده‌اند.
- فاز ۵: پکیج `config` و تست‌های آن کامپایل شدند؛ تست فاز ۵ اجرا نشد. `app` در اینجا کامپایل نشده است.
