# Alpine Terminal 1.8.4

This independent terminal app integrates Termux terminal-emulator and terminal-view v0.118.3, commit 5b657c6adf4304e5198951ce815fe0205dcac29c, from https://github.com/termux/termux-app. Copyright belongs to the respective authors. The app is distributed under GNU GPL version 3 only. See assets/notices for license texts and exceptions including Jack Palevich's Android Terminal Emulator. Changes on 2026-12-27 include the PTY adapter, clipboard, input, selection, rendering and Android resource integration inherited from Ubuntu Terminal, and Alpine session management.

The Alpine 3.25.1 aarch64 minirootfs retains its individual package licenses. See /lib/apk/db/installed inside the filesystem and https://gitlab.alpinelinux.org/alpine/aports.

Android runtime binaries are from the Termux aarch64 main repository at https://packages.termux.dev/apt/termux-main/. They include proot 5.1.107.106 and its loader, libtalloc 2.6.0 and libandroid-shmem 0.7. See https://github.com/termux/termux-packages/tree/master/packages for build recipes and source references. The PRoot dependency name and talloc SONAME were changed from libtalloc.so.2 to libtalloc.so for Android native library extraction. The binaries use the app's own library directory.
The optional installer downloads opencode-linux-arm64-musl 1.19.6 from npm. See assets/notices/opencode.txt.
The bundled ARM64 runtime packages libgcc and libstdc++ 15.2.0-r9 are from Alpine v3.25 main. See https://gitlab.alpinelinux.org/alpine/aports/tree/3.25-stable/main/gcc for package sources.

The Linux chess sprite atlas includes rasterized DejaVu glyphs. See assets/notices/DejaVu.txt.

The optional 4.14 kernel runtime libproot414.so is a static PIE build of Termux PRoot with musl and talloc. The source archive includes the local PRoot source and compatibility headers under compat414. The original Android runtime remains the default for other kernels.
