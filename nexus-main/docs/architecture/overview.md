# Architecture (Phase 1)

Android only, plain Kotlin + Jetpack Compose (no KMP).

Modules (dependency direction: app -> others, nothing depends on app):
- core: pure Kotlin. Connection state machine, logging, redaction. Unit tested on the JVM.
- data: SQLDelight schema (profiles, subscriptions). Sensitive columns are BLOB, to be encrypted with Android Keystore.
- design: theme (deep navy, graphite, electric blue), shared components, light/dark.
- app: Activity, navigation, Koin DI, localization (en, fa with RTL).

Planned: config (parsers), engine (libbox + VpnService), benchmark.

License: sing-box is GPL-3.0-or-later, so this app must be GPL-compatible and open source.
Add a LICENSE file (GPL-3.0) when creating the GitHub repo.
