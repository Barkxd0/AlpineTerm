# Alpine Terminal

Run Alpine Linux on **ARM64 Android 9+** without root. The terminal works offline. Optional OpenCode chat lets you work with AI in your project folder.

**[Download v0.5-beta APK](https://github.com/Barkxd0/AlpineTerm/releases/download/v0.5-beta/AlpineTerm-v0.5-beta.apk)** · [Release notes and checksums](https://github.com/Barkxd0/AlpineTerm/releases/tag/v0.5-beta)

![Alpine Terminal on Android showing OpenCode chat, the terminal, package store, themes, chat settings and app settings](docs/Alpine-Terminal-Gallery.png)

## Get started

Open the APK and tap **Install**. The first time you open Alpine Terminal, it unpacks Alpine Linux. When the shell prompt appears, you’re ready to go.

To check your Alpine version, run `cat /etc/alpine-release`. To install Bash and Git, connect to the internet and run `apk update && apk add bash git`.

For updates, open **Settings → Check for updates**. Save your work before tapping **Install**. Uninstalling the app or clearing its data erases private files and chats.

## OpenCode

Tap the **OpenCode** icon to install it. Choose a project folder and a model, then type your first message. Some providers require an API key.

- **Permissions** — Tap **Approvals** beside **Build** to choose which actions need your permission.
- **Bookmarks** — Long-press a message and tap **Bookmark message**. Open **Search chat → Saved** to find it again. Use **Code** or **Links** to filter the conversation. **Copy** collects matching messages as Markdown, oldest first.
- **Voice** — Tap the microphone to dictate a draft or hold it for voice chat. Android needs microphone access and a speech recognition service.
- **Projects** — Open **Workspace** to see tasks, queued messages and project memory.
- **Instructions** — Go to **Settings → Global Context** to write instructions or import a Markdown file. The app saves a local copy. Enabled instructions go to your model across projects, including queued tasks. Leave out passwords and API keys.
- **Files** — Save your work in `/mnt/output`. Open **Settings → Project storage** to find the folder on Android.

## Build from source

On Linux, install JDK 17, zip, Android SDK platform 35, Build Tools 34.0.0 and 36.0.0, and NDK 28.2.13676358. Set `ANDROID_HOME`, put `aapt2` on your `PATH`, then run `bash build.sh`.

The build uses a local signing key in `~/.android`. Keep it private and reuse it for updates.

## Credits

Alpine Terminal is licensed under GPL-3.0-only. See [third-party notices](NOTICE.md). Chat scrolling, recovery and activity grouping draw on [AntiGem’s chat UI](https://github.com/antigem/antigem/tree/8ff55c74436c7317a02f63152827676609025b63/app/src/main/java/ai/antigem/ui/chat) and [OpenCode backend](https://github.com/antigem/antigem/blob/8ff55c74436c7317a02f63152827676609025b63/app/src/main/java/ai/antigem/data/agent/opencode/OpenCodeChatBackend.kt).
