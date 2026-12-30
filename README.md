![Alpine Terminal](AlpineTerm-preview.png)

# Alpine Terminal

Run Alpine Linux on **ARM64 Android 9+** without root. The terminal works offline. Optional OpenCode chat lets you work with AI in your project folder.

**[Download v0.2-beta APK](https://github.com/Barkxd0/AlpineTerm/releases/download/v0.2-beta/AlpineTerm-v0.2-beta.apk)** · [Release notes and checksums](https://github.com/Barkxd0/AlpineTerm/releases/tag/v0.2-beta)

## Get started

1. Install the APK and open Alpine Terminal. The first launch unpacks Alpine Linux.
2. Run `cat /etc/alpine-release` to check the installation. To install packages online, run `apk update && apk add bash git`.
3. For AI chat, tap the **OpenCode** icon and follow the setup prompts. OpenCode installs separately. Some model providers require credentials.

## Chat and files

Tap the microphone to dictate an editable draft. Hold it for voice chat. Voice input uses Android’s speech recognition service and requires microphone access.

Open **Settings → Global Context** to import Markdown files or write instructions. Review and enable trusted files to include them in new native chat prompts and queued runs across projects. Imports are local copies. Keep secrets out of model prompts.

- Scroll up to pause automatic scrolling. Tap the highlighted down arrow to see new output.
- Tap an interrupted reply’s status to draft a continuation. Review it before sending.
- Open **Workspace** to manage tasks, queued prompts and project memory. Only share project context you trust your model provider to handle.
- Save files to `/mnt/output` in Alpine. **Settings → Project storage** shows the corresponding Android folder.

Back up important files and chats before uninstalling or clearing app data. Both actions erase private app storage.

## Build from source

On Linux, install JDK 17, zip, Android SDK platform 35, Build Tools 34.0.0 and 36.0.0, and NDK 28.2.13676358. Set `ANDROID_HOME`, put `aapt2` on your `PATH`, then run `bash build.sh`.

The build uses a local signing key in `~/.android`. Keep it private and reuse it for updates.

## Credits

Alpine Terminal is licensed under GPL-3.0-only. See [third-party notices](NOTICE.md). Chat scrolling, recovery and activity grouping draw on [AntiGem’s chat UI](https://github.com/antigem/antigem/tree/8ff55c74436c7317a02f63152827676609025b63/app/src/main/java/ai/antigem/ui/chat) and [OpenCode backend](https://github.com/antigem/antigem/blob/8ff55c74436c7317a02f63152827676609025b63/app/src/main/java/ai/antigem/data/agent/opencode/OpenCodeChatBackend.kt).
