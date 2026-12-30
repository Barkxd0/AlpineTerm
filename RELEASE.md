- **Built-in Cloudflare WARP rotation** now rotates across 10 Cloudflare anycast endpoints (`162.159.192.x`, `162.159.195.x`, `188.114.97.x`, ports `2408` and `500`), verifies live exit IPs via `/cdn-cgi/trace`, and skips duplicate IPs when hunting for a fresh quota exit.
- **Proxy pool auto-fallback**: accepts bare `host:port` lines (`:1080`, `:1081`, `:9050`, `:9150` default to `socks5://`) and automatically falls back to `socks5://` if an `http://` pool entry fails HTTP CONNECT.
- Includes **Approvals** beside **Build** in chat, upgraded built-in **Analyzer MCP** (`analyzer_dex`, `analyzer_anticheat`, ELF/JNI inspection, `dump.cs` xrefs/offsets, live `proc_info`/`maps_check`/`dumpsys`), 47 MCP catalog servers, and OpenCode Jailbreak switching/upgrade persistence.

## Install or update

Already using Alpine Terminal? Open **Settings → Check for updates**, tap **Download**, then **Install**.

For a first install, [download the APK](https://github.com/Barkxd0/AlpineTerm/releases/download/v0.4-beta/AlpineTerm-v0.4-beta.apk) and open it on an ARM64 phone or tablet running Android 9 or later.

<!-- Android version code 4 -->
