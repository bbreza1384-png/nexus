# NEXUS — گزارش بررسی سیستم Import و Parser (فاز ۱)

> **به‌روزرسانی پس از فاز ۲:** متن زیر وضعیت سورس *قبل از* فاز ۲ را توصیف می‌کند.
> در فاز ۲ موارد ۱، ۲، ۳، ۴، ۶، ۷ و ۱۰ بخش ۵ رفع شدند. مورد ۵ حالا هشدار می‌دهد. موارد ۸ و ۹ باقی مانده‌اند.

## روش و حدود اطمینان
- بررسی فقط با خواندن کد انجام شده است. هیچ کدی تغییر نکرده و هیچ تست یا بیلدی اجرا نشده است.
- قابلیت‌های موتور با سورس رسمی sing-box در تگ `v1.14.7` (کامیت `36c518d`) تطبیق داده شده است.
- فایل `libbox.aar` داخل پروژه نیست. ترکیب بیلد آن از workflow ها استنباط شده و خود باینری بررسی نشده است.

## ۱. نسخه موتور
- **sing-box 1.14.7**: تمام workflow های ساخت از Release با تگ `libbox-v1.14.7` استفاده می‌کنند.
- فقط `arm64-v8a`.
- تگ‌ها طبق `libbox3/4.yml` و `build_libbox`: `with_gvisor, with_quic, with_wireguard, with_utls, with_clash_api, with_usbip, with_openvpn, with_openconnect`.
- `with_naive_outbound` و `with_tailscale` حذف شده‌اند.
- `docs/engine/SINGBOX_VERSION.md` قدیمی است (می‌گوید 1.14.4) و باید اصلاح شود.

## ۲. معماری فعلی

```
ورودی (متن / کلیپ‌بورد / QR / فایل)
  └─ ServersScreen.importNow
       ├─ یک URL با http/https  → SubscriptionRepository → SubscriptionFetcher
       └─ سایر → ProfileRepository.importText
                   ├─ شروع با "{"  → کل JSON به‌عنوان پروفایل "json"
                   └─ LinkImport.parseMany → ProxyLinkParser → Map (یک outbound)
                          → رمزنگاری (SecretBox) → جدول profile
اتصال: ProfileRepository.resolved → SingBoxConfigBuilder.build(outbound, settings)
خروجی: ShareLink.of(outbound)
```

مدل داخلی فعلی `ParsedLink` است: **دقیقاً یک outbound** به‌صورت `Map<String, Any?>`.

## ۳. وضعیت فعلی پروتکل‌ها

| ورودی | وضعیت | توضیح |
|---|---|---|
| VLESS (`tcp/ws/grpc/httpupgrade/http`، TLS، Reality) | پشتیبانی، با نقص | بخش ۵ |
| VMess (قالب Base64-JSON) | پشتیبانی، با نقص | قالب URI خوانده نمی‌شود |
| Trojan | پشتیبانی، با نقص | |
| Shadowsocks (SIP002 و قدیمی، `obfs-local`، `v2ray-plugin`) | پشتیبانی | نام cipher اعتبارسنجی نمی‌شود |
| Hysteria2 (`salamander`) | ناقص | بدون port hopping و `gecko` |
| SOCKS5 | پشتیبانی | |
| JSON کامل sing-box | ناقص | بدون اعتبارسنجی ساختار، تنظیمات برنامه اعمال نمی‌شود |
| اشتراک Base64 یا متنی | پشتیبانی | |
| اشتراک JSON | ناقص | کل بدنه یک پروفایل می‌شود |
| QR (اسکن)، فایل (تا ۱ مگابایت)، کلیپ‌بورد | پشتیبانی | |

## ۴. آنچه موتور دارد ولی برنامه ندارد

| مورد | موتور 1.14.7 | کار لازم |
|---|---|---|
| TUIC | دارد (`with_quic`) | Parser |
| Hysteria 1 | دارد (`with_quic`) | Parser. سرعت آپلود و دانلود باید از لینک خوانده شود |
| AnyTLS | دارد | Parser |
| WireGuard | **فقط endpoint**، نه outbound | Parser و **تغییر Builder** |
| HTTP/HTTPS proxy | دارد | Parser و رفع تداخل با تشخیص اشتراک |
| SSH | دارد | Parser. کلید خصوصی و host key |
| ShadowTLS | دارد | **زنجیره دو outbound** با `detour`، تغییر مدل و Builder |
| ترنسپورت QUIC | دارد | فعلاً Parser رد می‌کند |
| Hysteria2 `server_ports`، `gecko` | دارد | تکمیل Parser |
| ECH، `certificate_public_key_sha256`، fragment | دارد | نگاشت پارامترها |
| Snell | دارد | در پرامپت درخواست نشده است |

## ۵. مشکلات تبدیل کشف‌شده

### اولویت بالا
1. **هشدارها به کاربر نمی‌رسند.** Parser هشدارهایی مثل «بررسی گواهی خاموش است» می‌سازد، ولی `ProfileRepository.importLinks` مقدار `warnings` را دور می‌ریزد.
2. **رمز دارای `/` لینک را خراب می‌کند.** `LinkUrlParser` قبل از جدا کردن `@`، متن را از اولین `/` می‌برد. رمزهای کدنشده Trojan و Hysteria2 با خطای «no port» رد می‌شوند. `?` و `#` هم مشکل مشابه دارند.
3. **هر متنی که با `{` شروع شود و JSON معتبر باشد پذیرفته می‌شود.** کانفیگ Xray هم به‌عنوان «sing-box JSON» ذخیره می‌شود و فقط هنگام اتصال خطا می‌دهد. آرایه `[...]` اصلاً شناخته نمی‌شود.
4. **VMess مقدار `allowInsecure` / `insecure` را نمی‌خواند** و `ShareLink` هم آن را در خروجی VMess نمی‌نویسد.

### اولویت متوسط
5. پارامترهای ناشناخته بی‌صدا حذف می‌شوند: `ech`، `pqv`، `mode` (مثل gRPC multi)، `authority`، `extra`، `packetEncoding`، `mport`.
6. `flow` اعتبارسنجی نمی‌شود. موتور فقط `xtls-rprx-vision` را می‌پذیرد، پس مقداری مثل `-udp443` هنگام اتصال خطا می‌دهد.
7. `packet_encoding` برای VLESS همیشه `xudp` است.
8. لینک Hysteria2 با چند پورت (`443,20000-30000`) «malformed» گزارش می‌شود.
9. `pinSHA256` نادیده گرفته می‌شود. فیلد موتور هش **کلید عمومی** است و معادل مستقیم هش گواهی نیست.
10. چند لینک در یک خط با فاصله جدا می‌شوند، پس نام دارای فاصله می‌شکند.

## ۶. QR و Subscription
- QR فقط اسکن دوربین است. خواندن QR از تصویر گالری وجود ندارد.
- QR چندبخشی و deep link (مثل باز کردن `vless://` از برنامه دیگر) پشتیبانی نمی‌شود.
- لینک `http://` همیشه اشتراک فرض می‌شود. در صفحه سرورها `allowHttp = false` است.
- YAML (Clash) شناخته نمی‌شود. در اشتراک، نتیجه «No supported servers» است.
- SIP008 پشتیبانی نمی‌شود.
- User-Agent برابر `NexusVPN/0.3` است. احتمال دارد بعضی پنل‌ها بر اساس آن قالب متفاوتی بدهند (بررسی‌نشده).

## ۷. محدودیت‌های واقعی موتور

| مورد | وضعیت در 1.14.7 |
|---|---|
| XHTTP / SplitHTTP | وجود ندارد (ترنسپورت است، نه پروتکل) |
| mKCP | وجود ندارد (ترنسپورت است) |
| SSR | حذف شده؛ فقط stub خطا دارد |
| Brook | وجود ندارد |
| VLESS Encryption | وجود ندارد |
| XTLS flow غیر از vision | وجود ندارد |
| Reality `spiderX` / `pqv` | فیلدی ندارد |
| NaiveProxy | از این بیلد حذف شده است |

**موارد وابسته به Xray:** XHTTP، mKCP، VLESS Encryption و تنظیمات اختصاصی آن‌ها. این موارد باید با پیام روشن رد شوند و به ترنسپورت دیگری تبدیل نشوند.

**نیازمند بررسی بیشتر:** سازگاری `headerType=http` روی TCP با ترنسپورت `http` موتور. فعلاً کد آن را رد می‌کند.

## ۸. نکات جانبی
- فایل‌های تکراری در ریشه پروژه (`ProxyLinkParser.kt`، `LinkImport.kt`، `ServersScreen.kt`، `ImportTests.kt`، `strings (1).xml` و مشابه) خارج از ماژول‌ها هستند. دو مورد اول با نسخه اصلی تفاوت دارند و احتمالاً قدیمی‌اند. ویرایش باید فقط روی `core/` و `app/` انجام شود.
- `ConfigRepository` و `ConfigInput` در مسیر فعلی اتصال استفاده نمی‌شوند.
- پروتکل‌های UDP با نام `"hysteria2"` در چند جا استثنا شده‌اند. TUIC، Hysteria 1 و WireGuard باید به همین استثناها اضافه شوند، وگرنه تست TCP آن‌ها را به‌اشتباه خراب نشان می‌دهد.

## ۹. فایل‌های مرتبط
`core/src/main/kotlin/app/nexusvpn/core/config/`:
`ProxyLinkParser`، `LinkImport`، `LinkUrl`، `ShareLink`، `SingBoxConfigBuilder`، `ConfigInput`، `JsonReader`، `MiniJson`، `Base64Lite`، `SubscriptionInfo`، `SecurityCheck`، `CountryGuess`

`app/src/main/kotlin/app/nexusvpn/`:
`engine/ProfileRepository`، `engine/SubscriptionRepository`، `engine/SubscriptionFetcher`، `engine/AutoConnector`، `engine/ServerDoctor`، `ui/ServersScreen`، `ui/SubscriptionsScreen`، `ui/DashboardScreen`

تست‌های موجود: `core/src/test/kotlin/app/nexusvpn/core/config/`

## ۱۰. نقشه فازهای بعد

**فاز ۲: زیرساخت مرکزی**
- مدل `NexusProfile`: outbound اصلی، outbound های وابسته (detour) و endpoint اختیاری.
- سازگاری کامل با رکوردهای فعلی (نقشه تک‌outbound). جدول دیتابیس تغییر نمی‌کند.
- رابط `ConfigParser` (`detect` / `parse`) و رجیستری آن. Parser های فعلی پشت همین رابط قرار می‌گیرند.
- `SingBoxConfigBuilder` با پشتیبانی endpoint و زنجیره.
- رساندن هشدارها به گزارش Import.
- رفع موارد ۱ تا ۴ بخش ۵.
- حفظ الگوریتم fingerprint برای رکوردهای تک‌outbound تا سرور تکراری ساخته نشود.

**فاز ۳:** TUIC، WireGuard (لینک و فایل `.conf`)، Hysteria 1، AnyTLS، و اصلاح استثناهای UDP.

**فاز ۴:** HTTP، SSH، ShadowTLS. پیام رد دقیق برای Brook، SSR، KCP و XHTTP.

**فاز ۵:** Clash / Meta (YAML)، JSON مربوط به Xray و sing-box، V2RayN، Shadowrocket، Surge، Quantumult X، QR از تصویر.
تصمیم لازم: خواندن YAML یا با Parser محدود داخلی انجام شود یا با یک وابستگی کوچک.

**فاز ۶:** یکپارچه‌سازی، مستندات و گزارش نهایی.
