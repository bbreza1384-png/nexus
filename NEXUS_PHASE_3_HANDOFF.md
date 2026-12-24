# NEXUS — گزارش تحویل فاز 3 (امنیت و پایداری موتور)

**وضعیت: کد کامل است و تست‌های JVM پاس شدند. بیلد Android، lint، بررسی SQLDelight و تست دستگاهی اجرا نشده‌اند؛ پس فاز هنوز «تأییدشده» نیست.**

## تغییرات
### قابلیت اطمینان موتور
- `EngineSlot`: در کل پردازه حداکثر یک موتور native. توقف حین راه‌اندازی، موتور را دقیقاً یک بار می‌بندد. موتورِ گیرکرده اجازهٔ ساخت موتور دوم نمی‌دهد.
- راه‌اندازی مهلت ۳۰ ثانیه‌ای دارد. «قطع اتصال» بیش از ۵ ثانیه منتظر فراخوانی native نمی‌ماند.
- بستن موتور در `onDestroy` دیگر روی main thread نیست.
- خطای پیش‌بینی‌نشده (مثلاً دیتابیس) پردازه را نمی‌اندازد؛ نشست محافظت‌شده مسدود می‌ماند.
- `CrashLoopGuard`: سه بار از دست رفتن پردازه با موتور روشن در ۱۰ دقیقه، موتور را متوقف نگه می‌دارد و ترافیک را مسدود می‌کند تا کاربر «تلاش دوباره» بزند.

### پایداری اتصال
- «متصل» فقط بعد از عبور واقعی درخواست از تونل اعلام می‌شود (اتصال اول هم).
- درخواست سلامت دیگر از اتصال keep-alive قدیمی استفاده نمی‌کند، و نتیجهٔ موتور قبلی نادیده گرفته می‌شود.
- جابه‌جایی بین دو Wi-Fi با نام رابط یکسان (`wlan0`) حالا تشخیص داده می‌شود.
- قطع مکرر (سومی به بعد در ۵ دقیقه) تأخیر ۵ تا ۶۰ ثانیه می‌گیرد؛ تونل مسدود می‌ماند.
- سروری که failover روی آن موفق شده، دفعهٔ بعد اول امتحان می‌شود؛ انتخاب تازهٔ کاربر اولویت دارد.
- هنگام نبود شبکه، فاصلهٔ بررسی تا ۵ ثانیه زیاد می‌شود.

### امنیت
- `ConfigValidator` برای JSON کاربر: رد کانفیگ بدون tun یا `auto_route`، بدون پروکسی، با tag نامعتبر، یا کاملاً direct.
- برنامهٔ NEXUS را نمی‌شود با JSON از تونل خارج کرد؛ `platform` در tun و `listen_port` در endpoint حذف می‌شوند.
- `openTun` رابط بدون مسیر را رد می‌کند.
- کلید PEM، `public_key`، `short_id` و `uuid` هم از لاگ حذف می‌شوند.

### عیب‌یابی
- دسته‌بندی خطا (`FailureKind`) و ثبت ۱۵۰ رویداد آخر، با حذف رمز و پوشاندن نام سرور و IP.
- صفحهٔ امنیت ← «اجرای عیب‌یابی» ← کارت «رویدادهای موتور» با دکمهٔ کپی گزارش.

## تغییر رفتار نسبت به قبل
- اگر gstatic و Cloudflare هر دو از مسیر سرور در دسترس نباشند، اتصال اول حالا **ناموفق** می‌شود (قبلاً «متصل» نشان می‌داد).
- بعضی JSONهایی که قبلاً اجرا می‌شدند حالا با پیام دلیل رد می‌شوند.

## فایل‌ها (M تغییر، A جدید)
```
M app/src/main/kotlin/app/nexusvpn/NexusApp.kt
M app/src/main/kotlin/app/nexusvpn/engine/DefaultNetworkMonitor.kt
A app/src/main/kotlin/app/nexusvpn/engine/Diagnostics.kt
M app/src/main/kotlin/app/nexusvpn/engine/NexusVpnService.kt
M app/src/main/kotlin/app/nexusvpn/engine/ProfileRepository.kt
M app/src/main/kotlin/app/nexusvpn/ui/SecurityScreen.kt
M app/src/main/res/values/strings_vpn.xml
M app/src/main/res/values-fa/strings_vpn.xml
M core/src/main/kotlin/app/nexusvpn/core/Logging.kt
M core/src/main/kotlin/app/nexusvpn/core/config/ConfigSanitizer.kt
A core/src/main/kotlin/app/nexusvpn/core/config/ConfigValidator.kt
A core/src/main/kotlin/app/nexusvpn/core/diagnostics/EventJournal.kt
A core/src/main/kotlin/app/nexusvpn/core/diagnostics/FailureKind.kt
A core/src/main/kotlin/app/nexusvpn/core/session/CrashLoopGuard.kt
A core/src/main/kotlin/app/nexusvpn/core/session/EngineSlot.kt
M core/src/main/kotlin/app/nexusvpn/core/session/SessionController.kt
M core/src/main/kotlin/app/nexusvpn/core/session/TunnelSlot.kt
A core/src/test/kotlin/app/nexusvpn/core/config/ConfigValidatorTest.kt
A core/src/test/kotlin/app/nexusvpn/core/diagnostics/DiagnosticsTest.kt
A core/src/test/kotlin/app/nexusvpn/core/session/CrashLoopGuardTest.kt
A core/src/test/kotlin/app/nexusvpn/core/session/EngineSlotTest.kt
A core/src/test/kotlin/app/nexusvpn/core/session/SessionStabilityTest.kt
A NEXUS_PHASE_3_HANDOFF.md
```

## نتیجهٔ تست
- ۱۷۴ تست `core` پاس شد (۱۴۰ قبلی + ۳۴ جدید) با kotlinc 2.0.21 و JUnit 4.13.2 و coroutines همراه کامپایلر، **نه با Gradle** (پروژه coroutines 1.9.0 دارد).
- تست‌های session و EngineSlot هشت بار پیاپی پاس شدند.
- فایل‌های `engine` تغییرکرده با stubهای دست‌نویس Android و libbox کامپایل شدند. امضاهای libbox از روی کد موجود ساخته شده‌اند، نه از AAR واقعی.
- `SecurityScreen.kt` و `NexusApp.kt` **کامپایل نشده‌اند**.
- تست‌های «integration» روی JVM و با درایور ساختگی‌اند؛ تست instrumented اندروید نوشته نشده است.

## وضعیت بیلد Android
اجرا نشد: مخازن Google، Maven و Gradle در این محیط در دسترس نبودند و `libbox.aar` هم در مخزن نیست. Gradle test، SQLDelight verify، lint و APK همه **اجرا نشده**. schema دیتابیس تغییر نکرده است.

## اعمال پچ
`nexus-phase3.zip` را در ریشهٔ مخزن بگذارید و workflow «Apply zip and build» را با همین نام اجرا کنید. این کار تست `core` و APK دیباگ را اجرا می‌کند.

برای lint و SQLDelight، در `.github/workflows/android.yml` دستی این دو task را به دستور gradle اضافه کنید (پچ به workflowها دست نمی‌زند، چون توکن GitHub Actions اجازهٔ push آن‌ها را ندارد):
`:data:verifySqlDelightMigration :app:lintDebug`

## ریسک‌های باقی‌مانده
- کشته‌شدن پردازه یا کرش native تونل را می‌بندد؛ فقط Lockdown اندروید جلوی ترافیک مستقیم را می‌گیرد.
- تشخیص کرش‌لوپ به راه‌اندازی مجدد سرویس توسط اندروید وابسته است.
- فراخوانی native گیرکرده را نمی‌شود کشت؛ تا برنگردد موتور جدید ساخته نمی‌شود و شاید Force stop لازم شود.
- در JSON کاربر، قوانین route همچنان می‌توانند بخشی از ترافیک را direct بفرستند؛ «متصل» یعنی درخواست سلامت موفق بوده، نه اینکه همهٔ ترافیک از پروکسی می‌رود.
- اتصال خودکار مهلت ۲۵ ثانیه دارد و روی شبکهٔ کند ممکن است پیش از پایان بررسی سلامت سراغ سرور بعدی برود.
- failover ممکن است سروری با بررسی گواهی خاموش را انتخاب کند (رفتار قبلی).
- `app/libbox.sha256` هنوز خالی است و فایل‌های تکراری ریشهٔ مخزن باقی‌اند.

## سناریوهای تست‌نشده (روی دستگاه)
| سناریو | انتظار |
|---|---|
| کرش یا kill پردازه، سه بار پیاپی | مسدود، پیام کرش‌لوپ، بدون اجرای موتور |
| Wi-Fi ↔ دیتا، و Wi-Fi ↔ Wi-Fi دیگر | اتصال ادامه یابد یا دوباره وصل شود، بدون نشت |
| قطع سرور حین اتصال | تشخیص، اتصال مجدد، سپس failover |
| قطع اتصال وسط «در حال اتصال» | TUN آزاد، آیکن VPN محو |
| revoke توسط VPN دیگر، ریبوت با Always-on | بدون کرش |
| Doze و خاموشی طولانی صفحه، مصرف باتری | بازیابی بعد از روشن شدن صفحه |
| نشت TUN/fd بعد از ده‌ها اتصال و قطع | تعداد fd ثابت |

برای اثبات نبود نشت، ترافیک را روی روتر یا سرور ثالث ضبط کنید.

## پیشنهاد برای فاز 4 (شروع نشده)
1. اول تأیید دستگاهی فازهای 2 و 3 و رفع نتایج آن.
2. lint و SQLDelight در CI، پین کردن libbox، پاکسازی فایل‌های تکراری.
3. تست instrumented برای سرویس و Keystore.
4. نمایش سرور فعال بعد از failover و گزینهٔ حذف سرورهای ناامن از failover.
5. Xray فقط بعد از پایدار شدن موارد بالا.
