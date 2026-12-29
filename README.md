![AlpineTerm icon](AlpineTerm-preview.png)

# Alpine Terminal 1.0.0-beta

Install AlpineTerm-v1.0.0-beta.apk on ARM64 Android 9 or later. Open Alpine Terminal to extract Alpine Linux into private storage. First launch works offline. The shell uses PRoot with a simulated root identity and requires Android to permit tracing child processes. No Android root, Termux installation or external service is required.

Run `cat /etc/alpine-release` to check the installation. With a network connection run `apk update` then `apk add bash git`. Press the on-screen ENTER key after exit to restart. Files survive session restarts. Uninstalling or clearing app data deletes them. Android may terminate background sessions.

## Workspace in 1.0.0-beta

Open chat settings and choose **Workspace**. The drawer folder shortcut opens it too. Hold Send to copy the current text to a draft. Attachments stay in the composer.

* **Runs** lets you edit drafts, start one or run all drafts for this project. Two jobs can run at once across projects. OpenCode starts each job in a fresh empty folder under `/root/AlpineRuns`. These folders share Alpine permissions. The original project is not copied. Reports retain up to 64,000 characters. Removing a record keeps its files. If Android stops the app, review interrupted jobs before creating a new draft. An accepted remote request may still be active.
* **Local model** sends a text prompt to a separately running Ollama server on this device at `127.0.0.1:11434`. Enter the exact installed model name. This is a single text generation with a saved report, without agent tools.
* **Plan** keeps a checklist per folder. Hold a task to copy it to the queue or remove it.
* **Memory** stores project instructions and links between facts. Instructions go to the selected model with each new prompt. Optional retrieval includes matching facts and file paths from the project in prompts. Enable it only for projects you want to share with the provider. Search the index offline by path or symbol.
* **Tools** searches the latest 100 matching tool records in this chat. **More** opens the MCP catalog and floating shell, changes the drawer shortcut and enables theme animation. Battery saver pauses the animation.
* **Compress session context** requests a model summary where the connected OpenCode service supports it. **Condense chat** prepares a new editable draft using short excerpts from the last 24 user and assistant messages.
* In code blocks the download icon saves to Output. The terminal icon opens a review window for Python, JavaScript and shell snippets. Run requires confirmation and the relevant interpreter in Alpine. Commands use the current folder, a fresh process, a 60-second timeout and a 64 KiB output preview. Only run trusted code. Stopping a command cannot undo file changes.

Chat pages keep placeholders for offscreen reply bodies. Expanded replies stay mounted. Recent session sync uses a matching tail of message IDs with a full refresh fallback. Chat storage uses Android preferences with a bounded recovery snapshot. Tasks, graph links and queued runs use SQLite.

## Phone layout

Tap OC in the terminal toolbar for OpenCode chat. If needed, run `install-opencode` in the shell and configure your provider before sending a message. The gear opens settings. Choose OpenCode settings for configuration. Below 600 dp wide, settings are grouped into three tabs. Setup shows installation and model settings, Network contains connection settings, and Tools includes MCP servers and the virtual screen. At 600 dp and above, OpenCode shows all sections on one page.

Open the terminal menu and tap Settings to preview the terminal text size. New phone installs start at 12 dp. Saved sizes take precedence. Short windows at least 600 dp wide use one row of shortcut keys to leave more room for output.

## OpenCode chat

### Chat controls in 1.0.0-beta

On phones, initial setup hides the empty composer and keeps Terminal and Settings accessible. Use Show details for recent installer output. The empty chat shows three stacked starter actions. Artwork recedes when available height is limited. The jump button appears only in conversations.

The phone package store has an icon for Refresh, wrapping package names and adaptive category rows. The terminal toolbar, Settings and file lists use the same phone typeface as chat. Terminal output keeps its monospace font.

Phones under 600 dp smallest width use bundled DejaVu Sans in chat and OpenCode settings. The toolbar places Prompts, Terminal (>_) and Settings (sliders) beside the agent and thinking level. Hold an icon for its label. The drawer uses a status marker beside the age. Hold the marker for its full status. The model name remains tappable in the composer. Tablet layouts keep the previous toolbar and typography.

### Startup and health

- Tap the network and token readout or open **Settings → Health & Performance**. History timing measures local loading and view construction. Service timing includes connecting to an existing service. Model discovery is timed separately. The heap figure covers this Java process only.
- Idle shutdown defaults to off. Select 15, 30 or 60 minutes to stop the local chat service in the background. A running turn, visible chat or web screen, installation, or linked terminal prevents the timer from stopping it. Android can delay timers during sleep.
- Swipe right from the left edge to open Sessions or left to close. The system Back gesture can take priority. Use the copy icon beside OpenCode to copy the complete reply. Pinch in the expanded code viewer to resize text.
- A local service check runs after 30 seconds without a turn event while chat is visible. A warning leaves the original request alone. The app only retries a disconnected submission automatically when it knows the prompt has yet to be posted.
- The app keeps a small cache of recently switched conversations. Recent history snapshots cover up to 40 rows within a 32,768-character budget. They can recover recent messages if the main conversation JSON becomes unreadable. They share the same preference file and cannot recover deleted app data.
- Chat warns below 256 MB free and removes day-old temporary command logs matching the app's own numeric bridge filename pattern.

OpenCode begins connecting while chat builds the interface and restores saved messages. During cold starts the app checks for a responding local service while the launcher is still running. It reads the version from the health response and loads the model list and default selection concurrently. These changes affect startup only. First-time installation and provider response times are separate.

- Alpine starts the shell after filesystem preparation. Optional OpenCode services initialize separately. The first launch still extracts Alpine.
- Connected means the local service responded. Model discovery continues in the background. Cached models stay available and the session list refreshes when opened. Automatic history refresh keeps your local copy if you start typing, send a turn or switch chats. Reopen the session for a manual refresh.
- While the UI is busy, consecutive streaming previews collapse to the latest snapshot. Final replies, tool events and errors stay in order.
 
- The Sessions drawer uses 82% of the window width up to 660 dp. Tap the visible chat strip on the right to dismiss it.

- The one-time change from dark Deep Sea to Midnight Aurora applies when upgrading from releases before 1.9.38. Tap the palette to select Deep Sea again. The + button and model selector use matching outlines. Tap + to attach files, or tap the model name to choose a model. Both menus use subdued panels and the selected theme accent.

- Press Home to minimize OpenCode. Tap the Alpine Terminal icon to resume. If Android removes the process, a fresh launcher start reopens the last saved chat when chat was active. Leaving chat for Terminal clears this preference.
- One generation runs at a time. The foreground service keeps its runner when the screen is recreated. Check Sessions for Running, Completed, Failed, Interrupted, Recovered or Stopped status on tracked turns. The background notification opens chat while it is active.
- Tap the expand icon beside Copy to inspect a code snapshot in a full-window viewer. Scroll vertically through numbered lines or horizontally across long lines. Copy uses the original code without line numbers.
- The transcript initially renders the newest 40 entries. Use **Load earlier messages** at the top to prepend another 40. Tool and reasoning cards count as entries. The app still keeps the local conversation data in memory. Remote history retrieval requests up to 3,200 records subject to server limits.
- The last successful model catalog appears during startup while the app refreshes it. Startup failures trigger up to three retries with increasing delays while chat is visible. Background streaming updates are throttled and the on-screen timer pauses while hidden.
- Tap the palette beside the gear or choose **Settings → Themes**. Swipe the previews to browse 16 themes. Tap a card to apply and save it immediately. Close with × or tap outside the panel. **Auto** follows Android night mode. **Nebula** has the violet star field and ringed planet. These choices affect OpenCode chat and leave the terminal palette alone.
- Choose **Chat appearance** for margins, text size, line spacing and haptics. Existing Frost, AMOLED and Light choices carry over.
- Open **Sessions** to see pinned chats first and other conversations grouped by date. Tap the new chat icon beside Search to start a chat. Tap Search to filter titles and project paths, then × to clear and close. Tap Pinned to show only pinned chats.
- Fenced code streams into a fixed nine-line preview. Copy includes all code received so far. After completion, tap Show more to expand long blocks. The finished response renders headings, bold and inline code, basic pipe tables, syntax colors and local image references. Tap the activity row to expand tool and thinking details. Scroll up to pause following. Tap the down arrow to jump back.
- An edit tool with before and after strings also offers **View changes** in its expanded card. Image previews are local, including supported paths under /root, /tmp, /shared, /mnt/android-projects and ./ in the project.
- Use **Terminal ↗** for the full OpenCode terminal client.
- During generation the speed estimate averages visible reply tokens over elapsed turn time. After completion the readout shows output tokens if supplied by step events. The health panel includes reported input and output counts. Without reported output the readout estimates local text and includes the draft. The percentage appears when a model reports its context limit. Hidden instructions, image costs and server compaction can change real provider usage.
- Home or Back during generation backgrounds the task. Android notifications must be enabled for completion alerts. Closing or force-stopping the app can interrupt a turn. Drafts autosave and streaming text is checkpointed. A failed event connection before submission can retry twice. After interrupted connections, up to eight history checks look for a completed matching turn. They do not repeat a prompt or replay commands. Reopen the session if recovery cannot verify the result.

### Status and navigation

The line above the chat controls starts with Thinking… and a five-bar wave. It shows the current phase and elapsed time, then hides the idle Ready label. The activity summary counts tool calls, thoughts, running tools and failures. After 15 seconds without a progress update it also shows how long the stream has been quiet. A quiet stream can still be working. The green version label in the header indicates successful startup only.

If a reply ends inside a fenced code block, tap the warning to draft a request for the complete file. Review it before sending. Your existing draft is preserved. After a disconnect or timeout, reopen the saved session to sync its history before retrying, especially if the task can change files.

Chat keeps equal side margins in both orientations, including split screen. At the standard width setting, at 600 dp and wider each margin is 2.8125% of the window width, capped at 33.75 dp. The chat wallpaper fills the window behind the status bar. Controls respect visible system bars, camera cutouts and the keyboard. On tablets (smallest width at least 600 dp), chat hides only the navigation bar outside multi-window mode. Swipe from the bottom to reveal it. The clock and battery remain visible over the wallpaper. Long-press a saved chat in Sessions for a centered menu to pin, rename or delete it.

On a new chat, choose a starter to insert an editable prompt at the cursor. Tap the connection status below the title to refresh OpenCode. Swipe the tools row horizontally on narrow screens.

Use the top-left menu to resume chats created here. The project pill opens the Alpine home and Android Projects folder picker. Selecting a folder starts a separate chat. The top-right plus starts a fresh chat in the current folder.

The composer switches between Build and Plan. Tap Default to enter a provider/model ID from `opencode models`. The CLI uses your installed OpenCode configuration. Use a vision model for pictures. Build may edit files in the workspace. Interactive permission prompts require using the terminal instead.

Tap the lower plus to attach pictures, camera shots or documents. Photos are converted to JPEG with a maximum dimension of 2048 pixels. Imported copies remain under /root with chat- filenames. Removing a chip excludes it from the next message and leaves the copy on disk. From files references existing Alpine or project files. The selected provider receives the submitted content. Session history in this screen is local to Alpine Terminal.

## Share a chat with the OpenCode terminal

Tap Terminal ↗ above the composer to start or resume the current chat in a dedicated terminal tab. Tap OC in that tab to reload the same history in chat. OpenCode terminal conversations appear alongside saved chats in Sessions when the service is available. Finish the active turn before switching clients. Standalone terminal processes are independent and may need to reopen a session to display newer messages.

Linked chats use the installed OpenCode server on an authenticated loopback port. The server starts on demand and stops when the main terminal activity is destroyed. The terminal client uses `opencode attach`. Existing unrelated shells are left alone. This needs an OpenCode build with serve, attach and the session HTTP API. For interactive approvals, use the terminal. The chat transcript shows text, attachment names and tool names. Sessions that have never been linked still use `opencode run`.

## Virtual screen orientation

New virtual screens start in Auto. Android can follow the foreground app’s orientation request where supported. Tap Rotate in the preview to select Auto, Landscape or Portrait for this virtual display. The choice lasts until the display stops. A game with a fixed aspect ratio may still have black bars.

Tap the keyboard icon to show or hide the text controls. Move transfers the front app to your phone. Collapse keeps the virtual screen running, subject to its idle timeout.

## Output folder

On launch Alpine Terminal creates `AlpineTerm/Output` in primary shared storage if the app has write access. Otherwise it uses `Projects/Output` under the app's Android media directory. Settings → Project storage shows the actual path. Enable shared storage there if needed, then restart existing shells and OpenCode. Changing permissions does not move old files.

Select the project pill → Output → Use folder for a new chat, or write to `/mnt/output` from Alpine. New shells also provide `~/storage/output`. Files saved elsewhere stay in their original location.

## Files and storage

Open the terminal menu and tap Files and storage. Home shows Alpine /root,
Projects opens the Android media folder, and Storage shows the paths and
logical sizes of readable files. Home is included in the Alpine total.
Links are skipped. The installed APK, runtime helpers and Android caches
are outside the root filesystem.

Tap New for Folder, File, Text, Shell script, C++ or Python. The last four
pre-fill a suffix. Use File for any other name. Swipe left on a file or
folder to reveal Rename and Delete. Swipe right or press Back to close.
Holding a row also reveals the controls. Deletion requires confirmation. Type icons indicate a file
category and do not imply that the text editor can open binary files.
Only empty directories can be deleted. The UTF-8 code editor supports files
up to 512 KiB, Tab, Undo, Redo, Save and Ctrl+S. If another program edits
a file, copy your changes before reopening it.

Normal upgrades retain the private root filesystem. A normal Android
uninstall removes the package database, installed Linux packages, private
home and app-specific Projects folder. Back up important files to public
Downloads or Documents first. Deleting the downloaded installer alone
does not uninstall the application. The app never deletes public folders
as part of cleanup.

## Build

Use a Linux host with JDK 17, zip, Android SDK platform 35, build tools 34.0.0 and 36.0.0, NDK 28.2.13676358 and aapt2 on PATH. Set ANDROID_HOME to the SDK directory and run ./build.sh. An ARM64 host needs compatible SDK and NDK tools or x86-64 emulation. The script uses a local development signing key under ~/.android and creates one if missing. Keep that key private and retain it for updates. A new key cannot update an existing installation signed with another key.

The runtime directory contains prebuilt ARM64 Android dependencies. The assets directory contains the Alpine base archive and license notices. See NOTICE.md for provenance.

## Online installation

Run `apk update`, then `apk add curl bash libstdc++ git fastfetch`. Run `install-opencode` (`apk add bash && apk add curl && curl -fsSL https://opencode.ai/v2/install | bash`) to install OpenCode. Allow 500 MB free. Launch with `opencode`. Model providers need a connection and may require credentials.

The apk-online launcher runs the native Alpine apk with a temporary-file compatibility library limited to that command. Android rejects the anonymous-file linking operation. The library requests the existing named-file fallback. All commands use /etc/apk/repositories and normal signature verification. Rebuild the bundled library with sh native/build-apk-tmp.sh online/apk-tmp.so on ARM64 Linux.

## Native controls in 1.6

Save work before installing over the previous Alpine Terminal app. Android stops active sessions during the update. Keep the app installed so its private Alpine files remain in place.

Tap + to open up to six independent shells. Tap the boxed count beside + to see open shells. The active shell has a check mark. Tap a row to switch or × to close that shell. Ended shells count until closed. All sessions use the same Alpine filesystem. Closing the final shell exits the activity. The storefront button opens the package store and the keyboard button toggles the input method. The menu includes selection, jump to bottom, clear scrollback, restart, close, and terminal settings. Long press in the terminal for text selection.

Pinch to adjust the saved font size. Settings also control shortcut visibility, showing the keyboard on launch, a pure black background, and keeping the screen awake. CTRL and ALT apply to the next key. Shortcuts use one row at 800 dp or wider and two on narrower displays. Sessions are activity-owned and end if Android destroys the activity.

## Startup fix in 1.6.3

The shell switcher ignores early color notifications until the emulator is assigned. New installations and upgrades from 1.6 open the shell switcher. Existing Classic preferences are respected. Use the Classic header and Use shell switcher to switch back. Switching layouts closes active shells. If an uncaught Java exception occurs, the app saves exception types and stack frame locations locally and selects Classic for the next launch. No terminal transcript is collected.

## Project storage in 1.7.0

Open the three-dot menu and choose Project storage. Copy path gives you the phone path for your Android file manager. On the primary Android profile this is normally /storage/emulated/0/Android/media/dev.aiwolfie.alpineterm/Projects. In Alpine, use `cd ~/storage/projects`. Both paths refer to the same files. Use `vi filename` to edit text. Back up projects before clearing app data or uninstalling the app.

To work with existing Android shared folders, tap Enable and grant Files and media access. The app opens a new shell after approval when a slot is available. Start another shell manually after changing permissions in Android settings. The original shell retains its original mounts. The optional /sdcard binding is available when Android allows shared storage access. Under ~/storage the links are shared, downloads, documents, dcim, pictures, music and movies. Existing names are preserved. The original /shared folder stays private. This app does not request Android root or all-files manager privileges.

These are live paths. Commands can change or remove files in accessible folders. Android may restrict access to other apps' private folders. Shared volumes may not support Linux permissions, execute bits and symlinks. Use the Alpine home folder for tools that require them.

Run `bash tests/storage.sh` with an ARM64 Linux host and PRoot to test the path mappings using temporary directories. Set PROOT to an absolute executable path if needed.

## Android file picker and session notification in 1.8.1

Finish running work before installing over an older build. The update closes active shells. Keep the existing app installed so Android retains the filesystem.

Open Alpine once and wait for a prompt. In an Android editor that uses the system picker, choose Open or Open folder, expand the side menu and select Alpine. This root represents the shell home directory (/root). Navigate to storage/projects for the existing shared Projects folder. Select just the project you want to share. Granting an editor access to the whole home directory can expose credentials and configuration. The provider omits arbitrary symbolic links, device nodes and pipes. It supports creating, reading, writing, renaming and deleting files, and creating, renaming and deleting empty directories. The mapped Projects folder and the storage and home folders are protected against rename and deletion through the picker. Access through the picker needs no broad Android storage permission.

Allow notifications when prompted, or open the terminal menu and choose Notification settings. Enable notifications for Alpine Terminal and its Terminal sessions channel. Expand the notification for the following actions.

* Stay awake holds a partial CPU wake lock. The screen can still turn off. Tap Release wake lock to stop. This may increase battery consumption.
* Exit stops all Alpine shells, releases the lock, removes the notification and closes the terminal task. Save work first.

The displayed count covers running shells. Ended shells retained in the shell switcher do not count. Closing the last running shell releases the wake lock. Session state remains activity-owned. Android can still end the process or destroy the activity.

Run python3 tests/components.py with a JDK for host-side tests of provider operations and notification state using Android stand-ins. Device permission prompts and the Android file picker require separate device testing.

Version 1.8.1 requests immediate display of the foreground notification on Android 12 and above. When either layout regains focus, it checks for a missing notification and restores it if the app and channel are enabled. The check leaves an existing notification alone.

## OpenCode startup in 1.8.3

The shell now includes ~/.opencode/bin in PATH before installation, including through the default Alpine login profile. Existing profiles with an OpenCode path entry are kept intact. OpenCode itself is never replaced on upgrade. Start a fresh shell and run opencode --version or opencode from a project directory. The optional older install-opencode helper is unnecessary for an existing v2 install.

The APK includes signed Alpine ARM64 libgcc and libstdc++ packages. A separate PRoot process installs missing packages once without a /proc mount for compatibility with Android file linking. Interactive sessions retain /proc. If setup fails, inspect /opt/alpine-online/runtime.log. The directory /data/local/tmp is local to the guest. It does not grant access to Android shell files.

Run bash tests/opencode.sh on ARM64 Linux with PRoot for a fresh filesystem startup test using a placeholder executable to verify lookup. The app-specific OpenCode service port is stored by OpenCode, outside this APK.

## Alpine Display in 1.9.12

The X11 bridge uses XDamage when available to capture changed regions,
including their position on the display. Without libxdamage it falls back
to periodic capture. The app preserves existing files in Alpine on upgrade.

For software-rendered X11 games, install the dependencies once in Alpine.

    apk update
    apk add xvfb xauth libxtst sdl2 alsa-lib libxdamage
    alpine-run ./my-game

Supply any additional libraries your program needs. The default screen is 800x600.
The display supports up to 2048 pixels per axis and 2500000 pixels total.
The launcher uses Xvfb with cookie authentication, TCP disabled and no
window manager. The SDL2 path uses software rendering without GPU passthrough.
Android Back closes the display and ends the launched process. Save first.

### Game controls and sound

Games start fullscreen. Tap with two fingers inside the image or use F11 to
toggle the system bars. The app remembers this setting. The image keeps its
aspect ratio. Tap for primary click, hold for secondary click, drag to move
with the primary button held, and slide two fingers vertically to scroll.
A physical mouse can send left, middle, right, hover and wheel events.
The display forwards common hardware keys. Gestures emulate mouse events.

With alsa-lib installed, alpine-run connects the default ALSA output to
Android AudioTrack at 48 kHz, signed 16-bit stereo over a private socket.
SDL2 uses ALSA. Games that select a different audio backend or close
inherited descriptors may require configuration. Only playback is supported.
Use ALPINE_AUDIO=0 alpine-run ./my-game for silent SDL2.

To check SDL2, run the following and tap the red rectangle. It turns green
and returns to the shell. With ALSA enabled it plays a short test tone.

    cp /opt/alpine-online/sdl-check /tmp/sdl-check
    chmod +x /tmp/sdl-check
    alpine-run /tmp/sdl-check

The display protocol is in graphics/display.h. The foreground terminal
title identifies a random socket in the private /tmp mount. The Android
activity verifies peer UID, receives pixel updates, scales them and returns
input coordinates. No web service is involved.

## Rebuild the Linux components

Use ARM64 Alpine with gcc, musl-dev, libxtst-dev, libx11-dev,
libxdamage-dev and sdl2-dev. Run sh graphics/build.sh before the Android
build to rebuild the bridge and test program. The default build uses the
included binaries.

The 48 PNG file icons are in res/drawable-nodpi. To regenerate them
with Cairo and DejaVu Sans, run the following in the project directory.

    g++ graphics/fileicons.cpp -lcairo -o /tmp/fileicons && /tmp/fileicons

## Package store in 1.9.12

On phones, open the terminal menu and select Package store. On wider screens, tap the storefront between + and the keyboard. Popular lists common tools.
Android lists ADB, Fastboot, Java toolchains, Gradle and native build tools.
These packages do not include a complete Android SDK or Android Studio.
Device access and USB permissions depend on the Android host.

Tap the terminal icon beside Refresh to see live apk output or copy the most recent operation. Closing the panel leaves the command running. The log keeps the last 64 Ki characters until you leave the store or start another operation.

Search looks across the local Alpine package indexes. Tap Refresh to download them.
Clear the search to return to your previous tab.
Tap Install to confirm a download with its dependencies. Installed shows
local package versions. Manage can update one package. For curated packages
it can also simulate removal and show what would be removed before confirming.
Use the terminal for other removals. Keep the app open during transactions.
The store runs apk inside the same Alpine installation as the terminal.


## Redmi Note 7 Pro compatibility

On Android kernels reporting 4.14.x the app uses the bundled static PRoot build for setup, shell sessions and package management. The standard tracer repeatedly restarted the first child creation on the tested Redmi kernel. Install this update over the existing APK to retain the Alpine filesystem.

## Workspace tools in 1.0.0-beta

Open OpenCode settings → Tools → MCP servers and enable the built-in alpine-bridge. Reconnect OpenCode if its tool list is stale. These tools run when called. There is no additional daemon, automatic backup schedule or continuous health polling.

Use an existing project path such as `/root/demo` or `/mnt/android-projects/demo`. Choose a specific directory so the snapshot and notes belong to the right project. Notes and snapshots live in private app storage keyed by path. Moving a project changes that key. Clearing app data removes saved notes and snapshots. Tool results may enter model context, so avoid secrets.

| Tool | How to use it |
| --- | --- |
| workspace_index | Supply project and an optional query for filenames or declaration outlines. The in-memory cache holds up to 2,048 files and compares size and modification time. Use refresh after edits preserving both. A scan reads at most 24 MiB of source with a 512 KiB per-file limit. Narrow the path for large trees. |
| workspace_diagnostics | Supply project and either log text or a relative file up to 2 MiB. Returns up to 30 distinct potential issues with build log line numbers. It does not run the build. |
| workspace_snapshot | Supply project and action create, list, restore or delete. Use the exact saved id to restore or delete. Restore writes a new Recovered-snap-… folder inside the project. Compare files before copying changes back. |
| workspace_memory | Supply project and action read, append with text, or clear. Keep notes under 16 KiB per project. Ask OpenCode to read them when resuming work. |
| workspace_health | No arguments. Checks the stored OpenCode endpoint, free app storage and Android memory pressure. An unreachable endpoint can mean a stopped service or a connection failure. |

Snapshots preserve file contents only. Each project can hold five snapshots, up to 32 MiB each and 8 MiB per file. Indexing and snapshots exclude hidden paths, symlinks, common private key extensions, Recovered- folders and directories named build, target, dist, out, node_modules, vendor, venv or __pycache__. Walks stop above 12,000 entries or 48 nested directories. Use version control and external backups for long-term recovery.

Example request — “Read the workspace notes for /root/demo, index its source and create a snapshot before changing files. After the build, analyze build/output.log and append the remaining work to project notes.”

## Reading live replies in 1.0.0-beta

Scroll up to pause automatic following. Return to the end or tap the round down arrow to follow new output. Expanding detailed output holds the current reading position. Streaming previews update less often while offscreen. When an event stream is quiet for a minute, the bridge can check for a matching completed turn in saved history without submitting another prompt.

The native Android implementation adapts interaction patterns reviewed in [AntiGem's chat screen](https://github.com/antigem/antigem/blob/8ff55c74436c7317a02f63152827676609025b63/app/src/main/java/ai/antigem/ui/chat/ChatScreen.kt) and [OpenCode backend](https://github.com/antigem/antigem/blob/8ff55c74436c7317a02f63152827676609025b63/app/src/main/java/ai/antigem/data/agent/opencode/OpenCodeChatBackend.kt).

## Work and progress reports in 1.0.0-beta

The native timeline keeps each run of tool calls and thoughts together until the next assistant message. A report ends the current run. Later work gets its own timer, preview and failure counts. Expand a summary to see individual steps. Finished single steps are directly expandable. Late tool results update the original step.

This follows the interaction model of [AntiGem step groups](https://github.com/antigem/antigem/blob/8ff55c74436c7317a02f63152827676609025b63/app/src/main/java/ai/antigem/ui/chat/ChatFeedCache.kt). AlpineTerm keeps its OpenCode connection and session storage. Reports come from the model. If the model works silently until its final reply, the timeline shows one continuous work group. Older saved rows without start timestamps show counts without an invented elapsed time.
