#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
proot=${PROOT:-proot}
d=$(mktemp -d)
trap 'rm -rf "$d"' EXIT
mkdir -p "$d"/{root,projects,phone/Download,phone/AlpineTerm/Output}
tar xzf assets/alpine-rootfs.tar.gz -C "$d/root"
run() {
 PROOT_TMP_DIR="$d" PROOT_NO_SECCOMP=1 "$proot" -0 -r "$d/root" -w /root -b /dev -b /proc \
  -b "$PWD/online:/opt/alpine-online" -b "$d/projects:/mnt/android-projects" -b "$d/phone/AlpineTerm/Output:/mnt/output" "$@"
}
run /usr/bin/env -i PATH=/bin:/usr/bin HOME=/root ALPINE_OUTPUT=/mnt/output ALPINE_PROJECTS=/mnt/android-projects /bin/sh -ec '
sh /opt/alpine-online/setup.sh
test ! -e ~/storage/shared
echo report > ~/storage/output/report.txt
echo file > ~/storage/projects/test.txt
mkdir ~/storage/music
echo preserved > ~/storage/music/track'
test "$(cat "$d/projects/test.txt")" = file
test "$(cat "$d/phone/AlpineTerm/Output/report.txt")" = report
echo edit > "$d/projects/test.txt"
run -b "$d/phone:/sdcard" /usr/bin/env -i HOME=/root PATH=/bin:/usr/bin ALPINE_OUTPUT=/mnt/output ALPINE_PROJECTS=/mnt/android-projects ALPINE_SHARED=/sdcard /bin/sh -ec '
sh /opt/alpine-online/setup.sh
test "$(cat ~/storage/projects/test.txt)" = edit
test "$(cat ~/storage/music/track)" = preserved
test "$(cat ~/storage/shared/AlpineTerm/Output/report.txt)" = report
echo from-alpine > ~/storage/downloads/example
test "$(cat ~/storage/shared/Download/example)" = from-alpine'
test "$(cat "$d/phone/Download/example")" = from-alpine
echo "Storage checks passed"
