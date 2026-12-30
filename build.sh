#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk=${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}
version=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml)
[[ $version =~ ^[0-9][A-Za-z0-9._+-]*$ ]] || { echo "Invalid Android version name" >&2; exit 1; }
apk="AlpineTerm-v$version.apk"
tools="$sdk/build-tools/34.0.0"
platform="$sdk/platforms/android-35/android.jar"
ndk="${ANDROID_NDK_HOME:-$sdk/ndk/28.2.13676358}"
cc="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android28-clang"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
mkdir -p "$out"/{classes,lib/arm64-v8a}

mkdir -p "$out/assets"
cp -r assets/notices assets/alpine-rootfs.tar.gz online "$out/assets/"
cp assets/offline/libgcc-*.apk assets/offline/libstdc++-*.apk "$out/assets/online/"
cp runtime/arm64-v8a/*.so "$out/lib/arm64-v8a/"
"$cc" -Wall -Wextra -Werror -O2 -fPIE -pie -Wl,-z,max-page-size=16384 \
    native/alpterm.c -o "$out/lib/arm64-v8a/libalpterm.so"
aapt2 compile --no-crunch --dir res -o "$out/res.zip"
aapt2 link --java "$out" -o "$out/app.apk" --manifest AndroidManifest.xml \
    -I "$platform" -A "$out/assets" "$out/res.zip"

javac --release 11 -cp "$platform" -d "$out/classes" \
    $(find src native/com "$out/dev" -name "*.java")

java -Xmx512m -cp "$sdk/build-tools/36.0.0/lib/d8.jar" com.android.tools.r8.D8 \
    --min-api 28 --lib "$platform" --output "$out" \
    $(find "$out/classes" -name "*.class")

(cd "$out"; zip -q -9 app.apk classes.dex lib/arm64-v8a/*.so)

align=("$tools/zipalign")
if [[ $(uname -m) = aarch64 ]] && file "$tools/zipalign" | grep -q x86-64; then
    align=(qemu-x86_64 -L / "$tools/zipalign")
fi
"${align[@]}" -f 4 "$out/app.apk" "$out/aligned.apk"

key="$HOME/.android/alpine-terminal.jks"
mkdir -p "$HOME/.android"
if [[ ! -f "$key" ]]; then
    (umask 077; keytool -genkeypair -keystore "$key" -storepass android -keypass android \
        -alias alpine -keyalg RSA -keysize 3072 -validity 3650 \
        -dname 'CN=Alpine Terminal Local Build')
fi
"$tools/apksigner" sign --ks "$key" --ks-key-alias alpine --ks-pass pass:android \
    --out "$apk" "$out/aligned.apk"
"$tools/apksigner" verify --verbose "$apk"
