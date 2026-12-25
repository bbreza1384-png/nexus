# NEXUS — فاز 7A: ممیزی و اصلاح

دامنهٔ ممیزی: NexusVpnService، مسیرهای routing دو موتور، پروسهٔ Xray و Binder، Redactor، SecretBox، تنظیمات build و انتشار.
ممیزی کل مخزن نیست: SessionController، NetworkGate، اشتراک‌ها و UI دوباره خط‌به‌خط بررسی نشدند.

## یافته‌ها و اصلاحات
| شدت | مشکل | وضعیت |
|---|---|---|
| بالا | DoT به 172.19.0.2 با قانون «private → direct» به شبکهٔ محلی می‌رفت (هر دو موتور). از خواندن کد؛ روی دستگاه بازتولید نشده | اصلاح شد |
| بالا (انتشار) | APK دیباگ با کلید موقت هر runner امضا می‌شود و قابل دیباگ است | workflow نسخهٔ release امضاشده می‌سازد؛ کلید لازم است |
| متوسط | Redactor کلیدهای pass، publicKey، shortId را پنهان نمی‌کرد | اصلاح شد |
| کم | تغییر شبکه تا health check دوره‌ای بررسی نمی‌شد | اصلاح شد |

## پذیرفته‌شده و باقی‌مانده
- ترافیک به آدرس‌های خصوصی (LAN) عمداً خارج از پروکسی است.
- `usesCleartextTraffic=true` برای اشتراک‌های HTTP کاربر.
- بدون Always-on + Lockdown، کشته شدن کل سرویس VPN ترافیک را مستقیم می‌کند.
- R8 نسخهٔ release هرگز اجرا نشده است.
- lint فقط گزارش می‌دهد و بیلد را متوقف نمی‌کند.

## نتایج
| تست | نتیجه |
|---|---|
| بیلد و تست‌های فاز ۶ | PASS طبق اعلام کاربر |
| تغییرات 7A (unit، lint، APK) | NOT RUN |
| اتصال، DNS/IPv6 leak، تغییر شبکه، کشتن `:xray`، Always-on/Lockdown، reboot، باتری | NOT RUN |

## کلید امضا (یک بار، روی کامپیوتر خودتان، با JDK)
```
keytool -genkeypair -keystore nexus.keystore -alias nexus -keyalg RSA -keysize 4096 -validity 10000
[Convert]::ToBase64String([IO.File]::ReadAllBytes("nexus.keystore")) | Set-Clipboard
```
در GitHub: Settings ← Secrets and variables ← Actions:
`NEXUS_KEYSTORE_BASE64` (متن کلیپ‌بورد)، `NEXUS_KEYSTORE_PASSWORD`، `NEXUS_KEY_ALIAS` (nexus)، `NEXUS_KEY_PASSWORD`.
از فایل کلید و رمز نسخهٔ پشتیبان نگه دارید و آن را در مخزن نگذارید.
اولین نصب نسخهٔ release نیاز به حذف نسخهٔ قبلی دارد و داده‌های برنامه پاک می‌شود؛ قبلش لینک سرورها و اشتراک‌ها را ذخیره کنید.
