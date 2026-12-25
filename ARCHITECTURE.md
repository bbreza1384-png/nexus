# معماری

| ماژول | مسئولیت |
|---|---|
| `core` | منطق خالص: Parserها، ساخت کانفیگ، انتخاب موتور، SessionController، TunnelSlot |
| `data` | SQLDelight و مهاجرت‌ها |
| `design` | اجزای Compose |
| `app` | `NexusVpnService`، آداپتور موتورها، صفحه‌ها |
| `native/xray` | پوشش Go و JNI که `libnexusxray.so` را می‌سازد |

- `NexusVpnService` تنها مالک رابط VPN است (`TunnelSlot`).
- `SessionController` چرخه‌ی اتصال، اتصال مجدد، failover و حالت مسدود را اداره می‌کند.
- `EngineManager` در هر لحظه یک موتور اجرا می‌کند.
- sing-box (libbox) داخل پردازه‌ی برنامه است. Xray در پردازه‌ی `:xray` اجرا می‌شود و با Binder کنترل می‌شود؛ سوکت‌هایش را سرویس VPN محافظت می‌کند.

جزئیات بیشتر: `docs/architecture/`.
