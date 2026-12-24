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
4. For UDP-only protocols, exclude it from the TCP tests (search for `"hysteria2"` in `app/`).

## Adding a document format
Add a case to `FormatDetector` (and remove its message from `problem`), then an entry in `ImportReader.parsers`.

## Model
`NexusProfile.outbound` is the main sing-box object with tag `proxy`.
`detours` are extra outbounds it dials through; `isEndpoint` places the main object under `endpoints`.
A profile with neither is stored exactly as a plain outbound, so older records keep working.
