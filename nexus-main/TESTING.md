# تست

خودکار: ورک‌فلوی Build APK with Xray (تست‌ها، مهاجرت، اعتبارسنجی کانفیگ Xray، ساختار APK).

## روی گوشی (نتیجه را PASS / FAIL / NOT RUN بنویسید)
| # | سناریو | انتظار | نتیجه |
|---|---|---|---|
|1| نصب، اولین اجرا، حذف | بدون کرش | NOT RUN |
|2| اتصال و قطع با sing-box و Xray | سایت باز شود | NOT RUN |
|3| dnsleaktest.com و test-ipv6.com | DNS و IP اپراتور دیده نشود | NOT RUN |
|4| Wi-Fi به دیتا و برعکس | وصل بماند یا دوباره وصل شود | NOT RUN |
|5| سرور اشتباه یا قطع سرور | پیام روشن، مسدود بماند | NOT RUN |
|6| `adb shell am kill` / کرش `:xray` | مسدود و سپس اتصال مجدد | NOT RUN |
|7| Always-on + Lockdown و ریبوت | خودکار وصل شود | NOT RUN |
|8| یک ساعت صفحه خاموش | مصرف باتری ثبت شود | NOT RUN |
|9| `adb shell dumpsys meminfo app.nexusvpn.client` بعد از ۱۰ و ۵۰ اتصال | رشد پیوسته نباشد | NOT RUN |
|10| فارسی، روشن/تیره، فونت بزرگ | متن بریده نشود | NOT RUN |

Emulator با ABI غیر arm64 این برنامه را اجرا نمی‌کند؛ نتیجه‌ی Emulator و گوشی را جدا بنویسید.
