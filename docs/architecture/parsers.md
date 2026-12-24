# Import and parsers

```
input -> FormatDetector -> ImportReader -> DocumentParser -> ImportItem
                                             (share links -> LinkParsers -> LinkParser -> NexusProfile)
NexusProfile -> StoredProfile.encode -> encrypted database
StoredProfile.decode -> SingBoxConfigBuilder -> sing-box JSON
```

All files are in `core/src/main/kotlin/app/nexusvpn/core/config/`.

## Adding a share link format
1. Write an `object XxxParser : LinkParser`. Throw `IllegalArgumentException` with a user message on bad input.
2. Add it to `LinkParsers.all`, and its scheme to `LinkImport.NEXT_LINK` if missing.
3. Add it to `ShareLink.of` so it can be exported again.
4. For UDP-only protocols, add it to `Protocols.UDP` so it is left out of the TCP tests.

## Adding a document format
Add a case to `FormatDetector` (and remove its message from `problem`), then an entry in `ImportReader.parsers`.

## Model
`NexusProfile.outbound` is the main sing-box object with tag `proxy`.
`detours` are extra outbounds it dials through; `isEndpoint` places the main object under `endpoints`.
A profile with neither is stored exactly as a plain outbound, so older records keep working.

## Phase 4 protocols
| Input | Result | Limits |
|---|---|---|
| `http://`, `https://` proxy | `http` outbound | TCP only. Needs a port, no path, and a user or a `#name`; otherwise it is a subscription. |
| `ssh://` | `ssh` outbound | TCP only. No official link format. Without `host_key` the server is not verified. |
| `ss://` with `shadow-tls` (plugin or parameter) | `shadowsocks` with a `shadowtls` detour | TCP only unless `uot=1`. A bare `shadowtls://` is refused. |
| `ssr://` with `origin` + `plain` | `shadowsocks` | Any other SSR protocol or obfs is refused. |
| `brook://`, `kcp`/`mkcp`, `xhttp`/`splithttp` | refused | Not in sing-box 1.14.7. KCP and XHTTP are transports, not protocols. |

## Phase 5 formats
`ClashParser`, `XrayParser`, `SurgeParser` and `QuantumultParser` rewrite each entry as a share link (`Foreign.kt`),
so the link parsers stay the only protocol converters. Settings that are not read are listed in a warning.

| Format | Imported | Not imported |
|---|---|---|
| Clash / Meta (YAML or JSON) | `proxies` | rules, groups, providers, `dialer-proxy`, snell |
| Xray JSON (object or list) | server outbounds | routing, DNS, mux, fragment, chains, KCP, XHTTP |
| Surge / Shadowrocket `.conf` | `[Proxy]` lines | rules, groups, WireGuard sections, snell, TUIC v4 |
| Quantumult X | `[server_local]` or bare lines | SSR, SOCKS over TLS |
| V2RayN / Shadowrocket links | share links, base64 lists, URI and Shadowrocket forms of VMess/VLESS | |
| QR image | any of the above that fits in one QR code | multi-part QR |
