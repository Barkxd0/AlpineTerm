#!/usr/bin/env bash
# Host regression suite. Set PROOT to a host proot executable for storage tests.
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
sdk=${ANDROID_HOME:?Set ANDROID_HOME}/platforms/android-35/android.jar
src=src/dev/aiwolfie/alpineterm
python3 tests/chat-format-check.py "$out"
python3 tests/launcher-routing.py
python3 tests/chat-launch.py
python3 tests/chat-recovery.py
python3 tests/history-tail.py
python3 tests/workspace-queue.py
python3 tests/global-context.py
python3 tests/chat-report-order.py
python3 tests/chat-icons.py
python3 tests/reading-width.py
python3 tests/server-status.py
python3 tests/navigation.py
python3 tests/voice-chat.py
python3 tests/approvals.py
python3 tests/model-preferences.py
python3 tests/network.py
python3 tests/components.py
aapt2 compile --no-crunch --dir res -o "$out/res.zip"
aapt2 link --java "$out" -o "$out/test.apk" --manifest AndroidManifest.xml -I "$sdk" "$out/res.zip"
cases=(NetworkStatus Conversation SettingsSearch GlobalRules UpdatePolicy ModelDiscovery BubbleWidth RunIndex ContextDigest ChatTimeline ChatTail ChatHealth ChatRetry ServiceLaunch ReplyDispatch DrawerSize ChatHistory SessionIndex ChatTheme SelectionTap ReplyState ChatChanges ReplyBlocks FileType LocalFiles OutputFolder PhoneType InstallMeter Workspace)
files=("$src/Approvals.java" "$src/SetupProgress.java")
for name in "${cases[@]}"; do
    files+=("$src/${name/ChatRetry/ChatRunner}.java" "tests/${name}Test.java")
done
javac --release 11 -d "$out" -cp "$sdk" "$out/dev/aiwolfie/alpineterm/R.java" "$out/FormatCheck.java" tests/PhoneLayoutTest.java "${files[@]}"
run_test() { java -ea -Djava.awt.headless=true -cp "$out:$sdk" "$1"; }
run_test FormatCheck
run_test PhoneLayoutTest
for name in "${cases[@]}"; do run_test "dev.aiwolfie.alpineterm.${name}Test"; done
if [[ -n ${PROOT:-} ]]; then bash tests/storage.sh; else echo 'Storage integration skipped (PROOT unset)'; fi
