# Alpine Terminal

Offline-capable Alpine Linux 3.25.1 environment and OpenCode AI workspace for **ARM64 Android 9+**, with no root required.

**[Download v1.0 APK](https://github.com/Barkxd0/AlpineTerm/releases/download/v1.0/AlpineTerm-v1.0.apk)** · [Release notes and checksums](https://github.com/Barkxd0/AlpineTerm/releases/tag/v1.0)

![Alpine Terminal on Android showing OpenCode chat, terminal, package store, themes, chat settings and app settings](docs/Alpine-Terminal-Gallery.png)

## Highlights

- **Alpine Linux shell** — Full ARM64 userspace rootfs (`PRoot`) with offline `fastfetch`, `hwdata-pci`, `libgcc`, and `libstdc++`, plus `apk` package management when online.
- **OpenCode AI chat** — Streamed responses without flickering, full inline replies, virtualized full-output viewer (`Wrap: ON/OFF`), tool activity timeline, prompt editing, conversation branching, bookmarks, markdown copy, voice dictation/chat, and multi-project workspaces.
- **Built-in developer tools** — Integrated `alpine-bridge` & Analyzer MCP tools (`analyzer_dex`, `analyzer_anticheat`, ELF/JNI inspection, `dump.cs` xrefs/offsets, live `proc_info`/`maps_check`/`dumpsys`), customizable 47-server MCP catalog, REA desktop/mobile integration, and an interactive floating **Virtual screen** overlay.
- **Unified adaptive UI** — Smooth transitions, 17 color themes (including AMOLED and automatic day/night), custom chat toolbar, split-screen tablet layout, and built-in **Proxy pool** + **Fetch free exits** egress routing for OpenCode.
- **In-app updates** — Open **Settings → Check for updates** inside the app to download and install new releases with SHA-256 verification.

## Quick start

1. Install **AlpineTerm-v1.0.apk** on an ARM64 Android 9+ device.
2. Launch the app to unpack the bundled Alpine minirootfs into private app storage.
3. Open **Chat** to install OpenCode, pick a project directory and model, or stay in the terminal for local Linux tooling.
4. Save exported artifacts under `/mnt/output` (accessible from Android via **Settings → Project storage**).

## Build from source

Requirements on Linux: JDK 11+, `zip`, Android SDK platform 35, Build Tools `34.0.0` & `36.0.0`, and NDK `28.2.13676358` with `ANDROID_HOME` exported and `aapt2` on `PATH`.

```bash
bash build.sh
bash tests/check.sh
```

`build.sh` signs the APK with `~/.android/alpine-terminal.jks`. Keep the same keystore across updates.

## Credits

Alpine Terminal is licensed under **GPL-3.0-only**. See [third-party notices](NOTICE.md) for full license texts (`assets/notices/`).

- **Terminal emulation & runtime**: [Termux](https://github.com/termux/termux-app) (`terminal-emulator` & `terminal-view` v0.118.3), PRoot, `libtalloc`, `libandroid-shmem`, and [Alpine Linux](https://alpinelinux.org/).
- **Chat UI & OpenCode architecture**: adapted from [AntiGem](https://github.com/antigem/antigem/tree/8ff55c74436c7317a02f63152827676609025b63/app/src/main/java/ai/antigem/ui/chat) and its [OpenCode backend](https://github.com/antigem/antigem/blob/8ff55c74436c7317a02f63152827676609025b63/app/src/main/java/ai/antigem/data/agent/opencode/OpenCodeChatBackend.kt).
- **AI runtime & proxy feeds**: [OpenCode](https://opencode.ai/), [`monosans/proxy-list`](https://github.com/monosans/proxy-list), [`proxifly/free-proxy-list`](https://github.com/proxifly/free-proxy-list), and DejaVu fonts.
