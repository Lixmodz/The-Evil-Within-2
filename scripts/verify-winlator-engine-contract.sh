#!/usr/bin/env bash
set -euo pipefail

ENGINE="engine/winlator-ludashi"
MANIFEST="$ENGINE/app/src/main/AndroidManifest.xml"
GRADLE="$ENGINE/app/build.gradle"
SETTINGS="$ENGINE/settings.gradle"
ASSETS="$ENGINE/app/src/main/assets"
VALUES="$ENGINE/app/src/main/res/values/arrays.xml"
NATIVE="$ENGINE/app/src/main/cpp/CMakeLists.txt"
IMAGE_INSTALLER="$ENGINE/app/src/main/java/com/winlator/cmod/xenvironment/ImageFsInstaller.java"

test -f "$MANIFEST"
test -f "$GRADLE"
test -f "$SETTINGS"
test -f "$NATIVE"
test -f "$IMAGE_INSTALLER"
test -f "$VALUES"

# The pinned engine is an Android application, not a ready-made library.
grep -q "id 'com.android.application'" "$GRADLE"
grep -q "id 'org.jetbrains.kotlin.android'" "$GRADLE"
grep -q "id 'org.jetbrains.kotlin.plugin.compose'" "$GRADLE"
grep -q "include ':app'" "$SETTINGS"
grep -q 'android:name="com.winlator.cmod.WinlatorApplication"' "$MANIFEST"
grep -q 'android:name="com.winlator.cmod.MainActivity"' "$MANIFEST"
grep -q 'android:name="com.winlator.cmod.XServerDisplayActivity"' "$MANIFEST"
grep -q 'android:exported="true"' "$MANIFEST"

# Confirm key engine assets and resource directories exist in the pinned source.
for path in \
  container_pattern_common.tzst \
  alsa.tzst \
  pulseaudio.tzst \
  input_dlls.tzst \
  box64 \
  wowbox64 \
  fexcore \
  graphics_driver \
  dxwrapper \
  ddrawrapper \
  wincomponents \
  inputcontrols; do
  test -e "$ASSETS/$path" || {
    echo "Missing required upstream asset path: $ASSETS/$path" >&2
    exit 1
  }
done

grep -q 'turnip27.0.0' "$VALUES"
grep -q 'fexcore_version_entries' "$VALUES"
grep -q 'touchscreenInputModesEntries' "$VALUES"
grep -q 'add_library(vulkan_renderer SHARED' "$NATIVE"

# The upstream ImageFS installer clears the destination root. Keep this
# explicit destructive contract visible to CI; never call it on TEW2 data.
grep -q 'clearRootDir(rootDir)' "$IMAGE_INSTALLER"
grep -q 'LATEST_VERSION = 26' "$IMAGE_INSTALLER"
grep -q 'createImgVersionFile(LATEST_VERSION)' "$IMAGE_INSTALLER"

# TEW2 must remain the only launcher entry point until the engine is safely
# migrated and the XServer launch path is integrated intentionally.
TEW2_MANIFEST="app/src/main/AndroidManifest.xml"
grep -q 'android:name=".MainActivity"' "$TEW2_MANIFEST"
if grep -q 'com.winlator.cmod.MainActivity' "$TEW2_MANIFEST"; then
  echo "Winlator generic launcher activity must not become the TEW2 launcher." >&2
  exit 1
fi

echo "Winlator integration contract verified: application boundary, assets, resources, Vulkan target, and destructive ImageFS installer."
