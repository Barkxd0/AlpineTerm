#!/bin/sh
set -eu
cc=${ALPINE_CC:-gcc}
case "$("$cc" -dumpmachine)" in
    aarch64*-linux-*) ;;
    *) echo "Set ALPINE_CC to an ARM64 Linux GCC compiler" >&2; exit 1;;
esac
"$cc" -Wall -Wextra -Werror -O2 -fPIC -shared -nostdlib -fno-stack-protector \
    -Wl,-z,max-page-size=16384 -o "$1" native/apk_tmp.c
