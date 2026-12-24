# NEXUS — گزارش نهایی Import و Parser

موتور: **sing-box 1.14.7** (تنها موتور؛ Xray Core یا موتور دوم اضافه نشده است).

## وضعیت راستی‌آزمایی
- پکیج `core/config`، `Logging` و کد تست‌های config کامپایل شده‌اند.
- هیچ تست خودکار یا دستی و هیچ تست اتصالی در این کار اجرا نشده است. دسته‌بندی زیر بر پایه کد و ساختار تنظیمات sing-box است، نه آزمایش اتصال.
- بخش `app` در محیط توسعه کامپایل نشده است. بیلد فازهای ۴ و ۵ در GitHub سبز شد (گزارش کاربر). تغییرات فاز ۶ هنوز بیلد نشده‌اند.

## معماری
```
ورودی (متن / کلیپ‌بورد / QR دوربین یا تصویر / فایل / اشتراک)
 -> FormatDetector -> ImportReader
      -> لینک‌ها: LinkParsers
      -> Clash / Xray / Surge / Quantumult X: بازنویسی به لینک -> LinkParsers
      -> WireGuard .conf و JSON کامل sing-box
 -> NexusProfile -> StoredProfile (رمزشده) -> SingBoxConfigBuilder
```
برای هر پروتکل فقط یک مبدل وجود دارد. جزئیات: `docs/architecture/parsers.md`.

## ۱. Import و اتصال قابل‌پشتیبانی

| پروتکل | ورودی | توضیح |
|---|---|---|
| VLESS | لینک، Clash، Xray، QX | TCP، WS، gRPC، HTTPUpgrade، HTTP/2، TLS، Reality، flow vision |
| VMess | لینک (Base64، URI، Shadowrocket)، همه فرمت‌ها | همان ترنسپورت‌ها |
| Trojan | لینک و همه فرمت‌ها | |
| Shadowsocks | لینک، Clash، Xray، Surge، QX | SS2022، `obfs-local`، `v2ray-plugin` |
| Hysteria2 | لینک، Clash، Surge | `salamander` و port hopping با `mport` |
| Hysteria 1 | لینک، Clash | فقط udp و با سرعت آپلود و دانلود |
| TUIC v5 | لینک، Clash، Surge | |
| AnyTLS | لینک، Clash، Surge، QX | |
| WireGuard | لینک، `.conf`، Clash، Xray | به‌صورت endpoint |
| SOCKS5 | لینک و همه فرمت‌ها | |

## ۲. Import ممکن ولی اتصال محدود یا وابسته به تبدیل

| مورد | محدودیت |
|---|---|
| HTTP / HTTPS proxy | فقط TCP. path و هدر سفارشی از لینک خوانده نمی‌شود |
| SSH | فقط TCP. بدون `host_key` هویت سرور بررسی نمی‌شود. فرمت لینک استاندارد رسمی ندارد |
| Shadowsocks + ShadowTLS | فقط TCP مگر با `uot=1` |
| SSR با `origin` + `plain` | به Shadowsocks معمولی تبدیل می‌شود |
| JSON کامل sing-box | همان‌طور که هست اجرا می‌شود؛ تنظیمات برنامه روی آن اعمال نمی‌شود |
| Xray JSON | فقط سرورها. routing، DNS، mux و fragment منتقل نمی‌شوند |
| Clash / Meta | فقط `proxies`. rules، groups و providers منتقل نمی‌شوند. YAML با خواننده داخلی محدود خوانده می‌شود |
| Surge / Quantumult X / Shadowrocket conf | فقط خطوط سرور |
| گواهی pin شده (`pinSHA256`، `fingerprint`) | اعمال نمی‌شود و هشدار داده می‌شود |
| کلید ناشناخته در لینک یا فایل | در هشدار Import فهرست می‌شود (در بعضی فرمت‌ها ممکن است کامل نباشد) |

## ۳. غیرقابل‌پشتیبانی

### با موتور فعلی
XHTTP / SplitHTTP، mKCP، VLESS Encryption، SSR واقعی، Brook، XTLS flow غیر از vision، Reality `spiderX` / `pqv`، TUIC v4، Hysteria faketcp و wechat-video، AmneziaWG، SOCKS روی TLS، NaiveProxy (از این بیلد حذف شده).

### موتور دارد ولی در برنامه پیاده‌سازی نشده
Snell، ترنسپورت QUIC، ECH، Hysteria2 `gecko`، نوشتن چند پورت داخل آدرس لینک (`host:443,20000-30000`)، زنجیره دلخواه پروکسی (`dialer-proxy`)، TCP HTTP obfuscation (سازگاری بررسی نشده).

## ورودی‌های دیگر پشتیبانی‌نشده
QR چندبخشی، باز کردن لینک از برنامه دیگر (deep link)، SIP008، بخش WireGuard در فایل Surge.

## کارهای باقی‌مانده پیشنهادی
- فایل‌های تکراری و قدیمی در ریشه ریپو در هیچ ماژولی نیستند و می‌توان دستی حذفشان کرد: `DashboardScreen.kt`، `ImportTests.kt`، `JsonReader.kt`، `LinkImport.kt`، `NexusApp.kt`، `NexusRoot.kt`، `NexusVpnService.kt`، `ProfileRepository.kt`، `ProxyLinkParser.kt`، `SecretBox.kt`، `ServersScreen.kt`، `Nexus.sq`، `strings.xml`، `strings (1).xml`.
- `ConfigInput` و `ConfigRepository` مسیر قدیمی‌اند و در مسیر Import استفاده نمی‌شوند. برای حفظ تست‌های موجود دست نخورده‌اند.
- نوشتن تست برای پارسرهای فازهای ۴ تا ۶.
