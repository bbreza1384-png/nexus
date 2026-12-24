# NEXUS — گزارش تحویل فاز 4B (پیکربندی، دیتابیس، رابط کاربری)

**وضعیت: کامپایل و تست نشده است.** فقط SQL مربوط به migration با SQLite بررسی شد (schema حاصل با `Nexus.sq` یکی است).

## انجام‌شده
- `ConfigConversion.kt`: پیکربندی ذخیره‌شدهٔ نسخه‌دار، `SingBoxConfigConverter` و خطای صریح برای موتور یا نسخهٔ ناشناخته. blob ذخیره‌شده هرگز بازنویسی نمی‌شود.
- دیتابیس: `1.sqm` با ستون‌های `engineType`، `configVersion`، `preferredEngine`. رمزنگاری مثل قبل است.
- انتخاب موتور برای کل برنامه و هر سرور؛ تغییر آن هنگام اتصال، تونل را دوباره می‌سازد.
- ترجیح سرور در به‌روزرسانی اشتراک (هم‌نام) حفظ می‌شود.
- UI: تنظیمات ← موتور اتصال، دکمهٔ موتور در پنجرهٔ ابزار سرور، پیام‌های خطای فارسی و انگلیسی. Xray «موجود نیست» نشان داده می‌شود.
- تست‌ها: تبدیل پیکربندی، انتخاب ذخیره‌شده، `SessionController` با `EngineManager`، migration.

- تست Koin (`EngineModuleTest`) با موتور ساختگی، و تست دو راه‌اندازی هم‌زمان.

## تغییر نسبت به 4A
- تعریف‌های Koin موتور به `EngineModule.kt` رفت.
`ConfigFormat.SING_BOX_GENERATED` به `GENERATED` تغییر نام داد.

## انجام‌نشده
- `trafficStats` برای سینگ‌باکس همچنان `null` است.
- Rollback به موتور قبلی وجود ندارد؛ رفتار، مسدود ماندن امن است.
- UI روی دستگاه دیده نشده است.

## برای فاز 5
`XrayEngineFactory` و `ConfigConverter` مخصوص آن (از outbound سینگ‌باکس، با رد صریح فیلدهای پشتیبانی‌نشده)، ثبت در Koin، و اعلام `protocols` دقیق. JSON کامل سینگ‌باکس نباید به Xray داده شود.

## بررسی
1. «Apply zip and build» با `nexus-phase4b.zip` (شامل 4A هم هست).
2. تست migration در workflow اجرا نمی‌شود؛ این‌ها را دستی به دستور gradle اضافه کنید: `:app:testDebugUnitTest :data:testDebugUnitTest :data:verifySqlDelightMigration`
3. روی دستگاه: **نصب روی نسخهٔ قبلی** (بدون حذف برنامه) و بررسی ماندن سرورها؛ سپس اتصال، تغییر موتور حین اتصال، و سناریوهای گزارش 4A.
