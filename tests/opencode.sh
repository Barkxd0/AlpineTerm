#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
d=$(mktemp -d)
trap 'rm -rf "$d"' EXIT
mkdir -p "$d/root" "$d/online"
tar xzf assets/alpine-rootfs.tar.gz -C "$d/root"
cp online/* assets/offline/lib*.apk "$d/online/"
PROOT_TMP_DIR="$d" PROOT_NO_SECCOMP=1 "${PROOT:-proot}" -0 -r "$d/root" -w /root -b /dev -b "$d/online:/opt/alpine-online" /usr/bin/env -i HOME=/root PATH=/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin /bin/sh /opt/alpine-online/runtime.sh
test -f "$d/online/.runtime-ready"
run() {
 PROOT_TMP_DIR="$d" PROOT_NO_SECCOMP=1 "${PROOT:-proot}" -0 -r "$d/root" -w /root -b /dev -b /proc \
  -b "$d/online:/opt/alpine-online" /usr/bin/env -i PATH=/root/.opencode/bin:/usr/local/bin:/usr/bin:/bin:/sbin HOME=/root \
  /bin/sh -ec '/bin/sh /opt/alpine-online/setup.sh; exec /bin/sh -lc "$1"' sh "$1"
}
run 'set -e; cd /data/local/tmp; mkdir -p "$HOME/.opencode/bin"; ln -s /bin/true "$HOME/.opencode/bin/opencode"; command -v opencode; test -e /usr/lib/libstdc++.so.6; test -e /usr/lib/libgcc_s.so.1'
run 'test "$(command -v opencode)" = /root/.opencode/bin/opencode'
echo 'OpenCode startup checks passed'
