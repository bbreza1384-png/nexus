NEXUS VPN - Phase 1 unified package

This ZIP is structured at repository root for the existing GitHub Actions "Apply zip" workflow.
It contains project files from nexus-phase1-full.zip with the matching phase-1 patch overlay.
The .github/workflows directory is intentionally excluded because the existing Apply zip workflow rejects .github paths.
Keep the repository's existing workflows. After Apply zip succeeds, run Android CI manually.

Important: Phase 1 is not considered complete until Android CI passes and the libbox checksum is verified/pinned.
