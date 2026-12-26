# Third-party notices (direct dependencies)
Verify against each upstream license file and the resolved dependency tree before release.

| Component | Version | License |
|---|---|---|
| sing-box / libbox | 1.14.7 | GPL-3.0-or-later, with an added naming restriction |
| Xray-core (libnexusxray.so) | 26.12.22 | MPL-2.0 |
| Kotlin, kotlinx.coroutines | 2.0.21 / 1.9.0 | Apache-2.0 |
| AndroidX, Jetpack Compose | BOM 2024.10.01 | Apache-2.0 |
| Koin | 4.0.0 | Apache-2.0 |
| SQLDelight | 2.0.2 | Apache-2.0 |
| zxing-android-embedded, ZXing core | 4.3.0 | Apache-2.0 |

Not covered here: Go modules compiled into libbox and libnexusxray. Generate their lists from the pinned tags.
Also confirm you hold rights to the artwork in `res/drawable-nodpi`.
NEXUS itself: AGPL-3.0 (see LICENSE). Publish the corresponding source with every binary.
