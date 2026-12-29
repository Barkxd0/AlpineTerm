#!/bin/sh
set -eu
bundle=/opt/alpine-online
mkdir -p /usr/local/bin
cd /usr/local/bin
stage=$(mktemp -d .alpine-setup.XXXXXX)
trap 'rm -rf "$stage"' EXIT
# Publish only complete files, without replacing existing local commands.
publish() {
    mv -n "$stage/$1" "$1" 2>/dev/null || [ -e "$1" ] || [ -L "$1" ]
}
# Migrate only the unmodified downloader from versions 1.5 through 1.8.3.
if [ -f apk-online ] && [ ! -L apk-online ] &&
   [ "$(sha256sum apk-online | cut -d ' ' -f1)" = 4a2d656da8485ea6dd8aa12235cae417a80a7e7a549c54113cb325fb493fbba0 ]; then
    cp "$bundle/apk-online" "$stage/apk-online"
    chmod 755 "$stage/apk-online"
    mv -f "$stage/apk-online" apk-online
fi
if [ -f alpine-run ] && [ ! -L alpine-run ] &&
   { [ "$(sha256sum alpine-run | cut -d ' ' -f1)" = 32f656e0917c65057a8e2d777eebb9d6c013703cb5cb4a233ff8708e9cf2e20c ] ||
     [ "$(sha256sum alpine-run | cut -d ' ' -f1)" = 78ba7d72fe99238629497ed9fcc0deff8cfe796101b2bfc675fb407090fb011f ]; }; then
    cp "$bundle/alpine-run" "$stage/alpine-run"
    chmod 755 "$stage/alpine-run"
    mv -f "$stage/alpine-run" alpine-run
fi
if [ -f install-opencode ] && [ ! -L install-opencode ] &&
   [ "$(sha256sum install-opencode | cut -d ' ' -f1)" = 8cc0874e7046bb69bc720d2a21415cfae61ac3317ebea422bcae6cb91aebb364 ]; then
    cp "$bundle/install-opencode" "$stage/install-opencode"
    chmod 755 "$stage/install-opencode"
    mv -f "$stage/install-opencode" install-opencode
fi
for name in apk-online install-opencode alpine-run; do
    if [ ! -e "$name" ] && [ ! -L "$name" ]; then
        cp "$bundle/$name" "$stage/$name"
        chmod 755 "$stage/$name"
        publish "$name"
    fi
done
if [ ! -e apk ] && [ ! -L apk ]; then
    ln -s apk-online "$stage/apk"
    publish apk
fi

# Keep user-created paths intact, including existing and dangling links.
link_storage() {
    if [ ! -e "$HOME/storage/$1" ] && [ ! -L "$HOME/storage/$1" ]; then
        ln -s "$2" "$HOME/storage/$1" 2>/dev/null || [ -L "$HOME/storage/$1" ]
    fi
}
if [ ! -L "$HOME/storage" ] && { [ ! -e "$HOME/storage" ] || [ -d "$HOME/storage" ]; }; then
    mkdir -p "$HOME/storage"
    if [ -n "${ALPINE_OUTPUT:-}" ]; then link_storage output "$ALPINE_OUTPUT"; fi
    if [ -n "${ALPINE_PROJECTS:-}" ]; then
        link_storage projects "$ALPINE_PROJECTS"
    fi
    if [ -n "${ALPINE_SHARED:-}" ]; then
        link_storage shared "$ALPINE_SHARED"
        link_storage downloads "$ALPINE_SHARED/Download"
        link_storage documents "$ALPINE_SHARED/Documents"
        link_storage dcim "$ALPINE_SHARED/DCIM"
        link_storage pictures "$ALPINE_SHARED/Pictures"
        link_storage music "$ALPINE_SHARED/Music"
        link_storage movies "$ALPINE_SHARED/Movies"
    fi
fi

# This is a guest scratch directory, independent of Android's shell directory.
mkdir -p /data/local/tmp /etc/profile.d
profile=/etc/profile.d/90-alpine-opencode.sh
if [ ! -e "$profile" ] && [ ! -L "$profile" ] && ! grep -Fq '.opencode/bin' /etc/profile; then
    cp "$bundle/opencode-path.sh" "$stage/path.sh"
    mv -n "$stage/path.sh" "$profile"
fi
if [ -f "$bundle/runtime.log" ] && [ ! -f "$bundle/.runtime-ready" ]; then
    echo 'Runtime check failed. See /opt/alpine-online/runtime.log'
fi
