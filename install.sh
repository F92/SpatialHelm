#!/bin/bash
# 平时装流畅的 release 版。配对信息只有调试版写得进去，所以第一次装、换头显或改了配对时，会先装一下调试版写好，再换回来
set -eu
cd "$(dirname "$0")"
export ANDROID_USER_HOME="$PWD/.tools/user" ANDROID_HOME="${ANDROID_HOME:-$PWD/.tools/android}"
export HOME="$ANDROID_USER_HOME"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
pkg=space.picoagent.desk
apk=app/build/outputs/apk
test -s .private/hosts.json
test -s "$apk/release/app-release.apk"
adb get-state
adb shell getprop ro.product.device | grep -qx swan
if [ "${1:-}" = --pair ] || [ ! -e .private/sent ] || [ .private/hosts.json -nt .private/sent ] || ! adb shell pm list packages "$pkg" | grep -qx "package:$pkg"; then
  test -s "$apk/debug/app-debug.apk"
  adb install -r "$apk/debug/app-debug.apk"
  adb shell run-as "$pkg" mkdir -p files
  adb shell -T "run-as $pkg sh -c 'umask 077; cat > files/hosts.json'" <.private/hosts.json
  adb shell run-as "$pkg" wc -c files/hosts.json
  touch .private/sent
fi
adb install -r "$apk/release/app-release.apk"
# 提前编译好，第一次打开就顺
adb shell cmd package compile -m speed -f "$pkg"
adb shell am start -W -n "$pkg/.LaunchActivity"
