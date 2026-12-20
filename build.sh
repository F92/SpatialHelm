#!/bin/bash
set -eu
cd "$(dirname "$0")"
export ANDROID_HOME="${ANDROID_HOME:-$PWD/.tools/android}"
export ANDROID_USER_HOME="$PWD/.tools/user" GRADLE_USER_HOME="$PWD/.tools/cache"
export JAVA_HOME="${JAVA_HOME:-$PWD/.tools/j17/Contents/Home}"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PWD/.tools/gradle-8.10.2/bin:$PATH"
exec gradle --console=plain "${@:-:app:assembleDebug}"
