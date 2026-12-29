#!/bin/sh
set -e
bundle=/opt/alpine-offline
if [ ! -f "$bundle/.done" ]; then
    apk --repositories-file /dev/null --no-network --no-cache add "$bundle"/fastfetch*.apk "$bundle"/hwdata*.apk
    touch "$bundle/.done"
fi
if [ ! -f "$bundle/.opencode-1.19.6" ]; then
    if ! command -v opencode >/dev/null; then
        echo 'Installing OpenCode 1.19.6 offline...'
        apk --repositories-file /dev/null --no-network --no-cache add "$bundle"/lib*.apk
        mkdir -p /usr/local/bin
        tmp=$(mktemp /usr/local/bin/.opencode.XXXXXX)
        trap 'rm -f "$tmp"' EXIT
        tar xOzf "$bundle/opencode-1.19.6.tgz" package/bin/opencode > "$tmp"
        chmod 755 "$tmp"
        mv -n "$tmp" /usr/local/bin/opencode
    fi
    touch "$bundle/.opencode-1.19.6"
fi
