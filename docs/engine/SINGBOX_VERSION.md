# sing-box version pin

Candidate: 1.14.4 (seen in public libbox builds). NOT verified as the latest stable.
The master spec mentions 1.14.10, which could not be confirmed.

Action before Phase 2: open https://github.com/SagerNet/sing-box/releases, pick the latest
non-pre-release tag, write it here, and build libbox from that exact tag in CI.
Note: 1.14.0 removed the legacy DNS server format; generated configs must use the new format.
