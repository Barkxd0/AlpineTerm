#!/bin/sh
set -eu
bundle=/opt/alpine-online
set --
if ! /sbin/apk info -e libgcc >/dev/null; then set -- "$@" "$bundle"/libgcc-*.apk; fi
if ! /sbin/apk info -e libstdc++ >/dev/null; then set -- "$@" "$bundle"/libstdc++-*.apk; fi
if [ "$#" -gt 0 ]; then
    /sbin/apk --repositories-file /dev/null --no-network --no-cache add "$@"
fi
test -f /usr/lib/libgcc_s.so.1
test -f /usr/lib/libstdc++.so.6
/sbin/apk info -e libgcc libstdc++ >/dev/null
touch "$bundle/.runtime-ready"
