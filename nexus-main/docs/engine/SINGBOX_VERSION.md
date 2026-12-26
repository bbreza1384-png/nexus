# sing-box version pin

- Version: **1.14.7**, commit `36c518d82febfc36a2ce65ab5557ab14948e9afa`
- Asset: `libbox.aar` in release `libbox-v1.14.7`, arm64-v8a only, built without NaiveProxy and Tailscale
- Toolchain in `.github/workflows/libbox3.yml`: Go 1.26.11, NDK 28.0.13004108, JDK 17, gomobile version from sing-box `go.mod`
- Integrity: `app/libbox.sha256` (release builds fail without a matching pin)

## Reproducibility

Inputs are pinned, but bit-for-bit reproducibility has **not** been verified. The GitHub runner image and Android SDK tools can change.
The previously published asset was built by an older workflow (Go from `go.mod`, unpinned NDK).
Upstream applies extra patches to Go for its own releases; this build uses stock Go.

Note: 1.14.0 removed the legacy DNS server format; generated configs must use the new format.
