# NEXUS — گزارش تحویل فاز 4A (انتزاع موتور و adapter سینگ‌باکس)

**وضعیت: کد نوشته شده ولی کامپایل و تست نشده است** (در محیط تولید، کامپایلر Kotlin و Gradle وجود نداشت).

## ارزیابی معماری پیش از تغییر
- `SessionController` از قبل مستقل از موتور بود (`TunnelDriver`)؛ دست نخورد.
- `EngineSlot` و `TunnelSlot` عمومی و سالم بودند؛ دوباره استفاده شدند.
- وابستگی مستقیم به libbox در `NexusVpnService`، `NexusPlatform` و `DefaultNetworkMonitor` بود. گره اصلی سرویس بود (راه‌اندازی، callbackها و `openTun` با `TunOptions`).
- همهٔ importها به قالب outbound سینگ‌باکس تبدیل و ذخیره می‌شوند (`StoredProfile`). Xray به لایهٔ تبدیل نیاز دارد.
- در ریشهٔ مخزن نسخه‌های تکراری چند فایل هست.

## انجام‌شده
- `core/engine`: انواع موتور، capability، پیکربندی، خطا، وضعیت، `EngineRegistry`، `EngineSelector`، `EngineManager`، `TunSpec`.
- `SingBoxEngine.kt`: adapter. libbox فقط در این فایل، `NexusPlatform` و `DefaultNetworkMonitor` است.
- سرویس: انتخاب و اعتبارسنجی پیش از ساخت موتور؛ ساخت TUN از `TunSpec`.
- Koin: ثبت factory، registry، selector و manager.
- `EngineTest.kt`: تست‌های registry، انتخاب، شکست راه‌اندازی، توقف همزمان، تعویض موتور، مسیرهای TUN.

## تغییر رفتار
- موتور روی دستگاه بدون arm64 «ناموجود» گزارش می‌شود.
- خطای راه‌اندازی اولیهٔ libbox پیشوند «could not be initialized» دارد.

## محدودیت‌های 4A
- انتخاب کاربر و ترجیح هر پروفایل در `EngineSelector` هست ولی هنوز ذخیره و به سرویس داده نمی‌شود (همیشه خودکار).
- `trafficStats` برای سینگ‌باکس `null` است؛ آمار برنامه مثل قبل از `TrafficStore` می‌آید.
- `EngineHealth` و `VpnEngineProvider` جدا ساخته نشدند: وضعیت در `EngineStatus` و نقش provider در registry است.
- Rollback همان رفتار fail-closed قبلی است: رابط VPN باز می‌ماند و نشست مسدود می‌شود؛ به موتور قبلی برنمی‌گردد.

## باقی‌مانده: فاز 4B
1. مدل پیکربندی نسخه‌دار و مخصوص هر موتور، لایهٔ تبدیل و اعتبارسنجی، حفظ فیلدهای ناشناخته.
2. SQLDelight: migration `1.sqm` (موتور ترجیحی، پیکربندی موتور، نسخهٔ schema) و تست migration، بدون حذف پروفایل و با رمزنگاری.
3. Repository و اتصال `EnginePreference` (هر پروفایل و کل برنامه) به سرویس.
4. UI: انتخاب موتور، موجود/ناموجود، موتور فعلی، capabilityها، پیام خطای فارسی و انگلیسی. Xray «موجود» نشان داده نشود.
5. تست Koin و تست یکپارچهٔ `SessionController` با `EngineManager` (رفتار rollback و مالکیت TUN).

## بررسی
workflow «Apply zip and build» را با `nexus-phase4a.zip` اجرا کنید (`:core:test` و APK دیباگ).
روی دستگاه: اتصال لینک معمولی و JSON، تغییر DNS هنگام اتصال، split tunnel، IPv6، جابه‌جایی Wi-Fi/دیتا، قطع وسط «در حال اتصال».
