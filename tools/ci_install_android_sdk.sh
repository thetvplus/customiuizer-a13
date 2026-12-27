#!/usr/bin/env bash
set -euo pipefail

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Android SDK root is required}}"
platform="android-37.2"
build_tools="37.0.0"

android --no-metrics --sdk="$sdk" sdk install \
  "platform-tools" "platforms;$platform" "build-tools;$build_tools"

test -s "$sdk/platforms/$platform/android.jar"
test -x "$sdk/build-tools/$build_tools/aapt2"
