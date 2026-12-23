# Nexus VPN

Android VPN client (Kotlin, Jetpack Compose) built on sing-box 1.14.7 (libbox). arm64 only, Android 7+.

## Build
1. Run the workflow **Build and publish libbox** once (needed only when the sing-box version changes).
2. Run **Build APK**; the APK is attached to the release `latest-apk`.

Set the repository secrets `NEXUS_KEYSTORE_B64` and `NEXUS_KEYSTORE_PASSWORD` (key alias `nexus`)
so that every build is signed with the same key.

## Protocols
VLESS (incl. Reality), VMess, Trojan, Shadowsocks, Hysteria2, SOCKS, full sing-box JSON.
Transports: TCP, WebSocket, gRPC, HTTPUpgrade, HTTP/2.

Not supported, because they exist only in Xray-core: **XHTTP** and **VLESS Encryption (ML-KEM)**.
