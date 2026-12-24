# NEXUS — گزارش تحویل فاز 2B

**وضعیت: تست‌های JVM پاس شدند؛ بیلد Android اجرا نشده، پس فاز هنوز کامل تأیید نشده است.**

## انجام شد
- DNS: resolve نام سرور پروکسی به‌جای UDP ساده با DoH و در تلاش مجدد با DoT؛ همهٔ پورت ۵۳ داخل تونل hijack می‌شود.
- IPv6: تونل همیشه IPv6 را می‌گیرد؛ با خاموش‌بودن IPv6 این ترافیک reject می‌شود.
- مرکز امنیت: VPN، DNS، IPv6 و Kill Switch با پنج حالت؛ UNKNOWN هرگز امن حساب نمی‌شود. کانفیگ JSON دستی UNKNOWN است.
- حریم خصوصی: حذف ذخیرهٔ متن سادهٔ `active_input.txt` با مهاجرت به دیتابیس رمز‌شده؛ حذف مسیر/توکن لینک و رمزها از لاگ و خطای اشتراک.
- رمزنگاری AES-GCM با Keystore از قبل وجود داشت (`SecretBox`). schema تغییر نکرد.

## فایل‌ها
core: `SingBoxConfigBuilder.kt`، `Logging.kt`، `security/Security.kt`، `security/SecurityTest.kt`
app: `NexusVpnService.kt`، `EngineBridge.kt`، `NexusApp.kt`، `SubscriptionRepository.kt`، `ConfigRepository.kt`، `SecurityScreen.kt`، `strings_security.xml` (en/fa)

## تست و بیلد
- ۱۴۰ تست `core` با kotlinc 2.0.21 و JUnit پاس شد (نه با Gradle).
- اجرا نشد (دسترسی به مخازن Google/Maven/Gradle نبود): Gradle، SQLDelight verify، Android lint، APK.
- کد `app` کامپایل نشده است. تست integration برای Android (سرویس، Keystore، مهاجرت) نوشته نشد.

## ریسک‌ها
- شبکه‌ای که DoH و DoT به resolver را ببندد، نام سرور را resolve نمی‌کند (fallback متن‌ساده عمداً نیست).
- DNS سفارشی: resolve نام سرور پروکسی با 1.1.1.1 انجام می‌شود.
- وضعیت مرکز امنیت از پیکربندی است، نه تست نشت واقعی.
- برنامه‌های خارج از split tunnel محافظت نمی‌شوند.
- نام و آدرس سرورها در دیتابیس رمز نشده‌اند (فقط کانفیگ و اعتبارنامه). `usesCleartextTraffic` برای اشتراک HTTP روشن مانده.

## تست دستگاهی لازم
نشت DNS/IPv6 (ضبط روی روتر)، اتصال مجدد و failover، شبکهٔ IPv4-only و dual-stack، اتصال با DoH/DoT، مهاجرت از نسخهٔ قدیمی.
