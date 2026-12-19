# Nexus (Android)

Independent sing-box based VPN client. Status: Phase 1 (project shell, no engine yet).

Build: JDK 17 and Gradle 8.9 (CI uses `gradle`, no wrapper jar is committed yet).
Locally, run `gradle wrapper --gradle-version 8.9` once to generate ./gradlew.

    gradle :core:test :app:assembleDebug
