# NEXUS — گزارش تحویل فاز 5A (لایهٔ تنظیمات Xray)

**وضعیت: کامپایل و تست نشده است.** در محیط تولید، کامپایلر Kotlin، Go و Android SDK وجود نداشت.
در این نسخه Xray **اجرا نمی‌شود** و در برنامه همچنان «موجود نیست». کد `app` تغییری نکرده است.

## نسخه
- Xray-core `v26.12.22`، commit `cb0b20ee851d7fd68a903756b0c6ae3cd6486349`، از github.com/XTLS/Xray-core
- کتابخانهٔ نیتیو و ABI (هدف: arm64-v8a) در 5B ساخته می‌شود. workflow فعلی فقط کامپایل android/arm64 را آزمایش می‌کند.

## انجام‌شده
- `XrayOutbound.kt`: تبدیل سرور ذخیره‌شده (قالب سینگ‌باکس) به outbound ایکس‌ری. فیلد ناشناخته با ذکر نام رد می‌شود.
- `XrayConfig.kt`: تنظیمات کامل (inbound نوع tun، DNS رمزنگاری‌شده، routing، آمار)، `XrayTun.spec`، capabilityها و `XrayConfigConverter`.
- `XrayConfigTest.kt`: تست‌ها و تولید فایل‌های نمونه برای اعتبارسنجی با هستهٔ واقعی.
- `xray-verify.yml` (جدا از zip): ساخت Xray، اجرای `:core:test` و `xray run -test` روی نمونه‌ها.

## پروتکل‌ها و ترنسپورت‌ها
VLESS، VMess، Trojan، Shadowsocks، SOCKS5، HTTP/HTTPS — روی TCP، WebSocket، gRPC، HTTP Upgrade، TLS و REALITY.

## رد می‌شود (با خطای صریح)
- `allowInsecure` (از Xray حذف شده)
- VLESS و Trojan بدون TLS به سرور عمومی (Xray قبول نمی‌کند)
- VMess با alterId بیشتر از صفر، ترنسپورت HTTP/2، رمزهای قدیمی Shadowsocks و `aes-192-gcm` و `none`
- پلاگین Shadowsocks، ShadowTLS، WireGuard، پروتکل‌های QUIC، JSON کامل سینگ‌باکس

## تفاوت با سینگ‌باکس
تلاش دوم DNS مستقیم در سینگ‌باکس DoT است؛ اینجا هر دو بار DoH استفاده می‌شود.

## انجام‌نشده (فاز 5B)
1. **ساخت کتابخانه:** libbox و یک AAR دیگرِ gomobile در یک برنامه تداخل دارند (`libgojni.so` و کلاس‌های `go.*`).
   پیشنهاد: کتابخانهٔ c-shared با JNI خودمان، در پروسهٔ جدای `:xray`. باید پیش از نوشتن adapter اثبات شود.
2. **TUN:** ساخت رابط با `XrayTun.spec` و دادن یک نسخهٔ dup از descriptor با `xray.tun.fd` (تنظیم از سمت Go).
3. **جلوگیری از loop:** `VpnService.protect` برای سوکت‌های Xray. بستهٔ خود برنامه از VPN مستثنا نشود،
   وگرنه health check از بیرون تونل می‌گذرد و اتصال خراب را سالم نشان می‌دهد.
4. factory، سلامت، آمار، مدیریت crash، ثبت در Koin، UI و متن‌های فارسی.
5. ورود لینک‌های XHTTP و JSON ایکس‌ری (نیاز به ذخیره با `engine = "xray"`).
6. تست‌های startup/shutdown، مالکیت TUN، تعویض موتور، APK size، حافظه و باتری.

## بررسی روی دستگاه
برای 5A چیزی ندارد، جز اطمینان از اینکه APK مثل قبل نصب و وصل می‌شود.

## ممیزی فازهای قبل
گزارش‌های 4A و 4B می‌گویند کد کامپایل نشده بود. اینجا هم قابل بررسی نبود.
