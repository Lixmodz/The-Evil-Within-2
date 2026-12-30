#!/usr/bin/env bash
set -euo pipefail

ENGINE="engine/winlator-ludashi"
MANIFEST="$ENGINE/app/src/main/AndroidManifest.xml"
GRADLE="$ENGINE/app/build.gradle"
SETTINGS="$ENGINE/settings.gradle"
ASSETS="$ENGINE/app/src/main/assets"
VALUES="$ENGINE/app/src/main/res/values/arrays.xml"
NATIVE="$ENGINE/app/src/main/cpp/CMakeLists.txt"
JAVA="$ENGINE/app/src/main/java/com/winlator/cmod"
IMAGE_INSTALLER="$JAVA/xenvironment/ImageFsInstaller.java"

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

# Verify the actual Java entry points required by TEW2's future adapter.
for source in \
  "$JAVA/WinlatorApplication.java" \
  "$JAVA/XServerDisplayActivity.java" \
  "$JAVA/container/ContainerManager.java" \
  "$JAVA/contents/ContentsManager.java"; do
  test -f "$source" || {
    echo "Missing required Winlator engine source: $source" >&2
    exit 1
  }
done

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

# Native engine targets required for a real XServer + Vulkan session.
for target in \
  'add_library(winlator SHARED' \
  'add_library(fakeinput SHARED' \
  'add_library(vulkan_renderer SHARED' \
  'add_library(VkLayer_vulkan_pacer SHARED'; do
  grep -Fq "$target" "$NATIVE" || {
    echo "Missing required Winlator native target: $target" >&2
    exit 1
  }
done

# The upstream ImageFS installer clears the destination root. Keep this
# explicit destructive contract visible to CI; never call it on TEW2 data.
grep -q 'clearRootDir(rootDir)' "$IMAGE_INSTALLER"
grep -q 'LATEST_VERSION = 26' "$IMAGE_INSTALLER"
grep -q 'createImgVersionFile(LATEST_VERSION)' "$IMAGE_INSTALLER"

# The TEW2 app must remain the only launcher entry point.
TEW2_MANIFEST="app/src/main/AndroidManifest.xml"
grep -q 'android:name=".MainActivity"' "$TEW2_MANIFEST"
if grep -q 'com.winlator.cmod.MainActivity' "$TEW2_MANIFEST"; then
  echo "Winlator generic launcher activity must not become the TEW2 launcher." >&2
  exit 1
fi


# Verify the extracted runtime manifest exposes only the internal XServer
# entry point and its foreground notification service, never Winlator's launcher.
test -f winlator-engine/build.gradle
test -f winlator-engine/src/main/AndroidManifest.xml
grep -q 'android:name="com.winlator.cmod.XServerDisplayActivity"' winlator-engine/src/main/AndroidManifest.xml
grep -q 'android:exported="false"' winlator-engine/src/main/AndroidManifest.xml
grep -q 'android:name="com.winlator.cmod.services.NotificationService"' winlator-engine/src/main/AndroidManifest.xml
grep -Fq 'contents.syncContents();' app/src/main/java/app/tew2/android/WinlatorTew2ContainerFactory.java
grep -q 'FOREGROUND_SERVICE_SPECIAL_USE' winlator-engine/src/main/AndroidManifest.xml
if grep -q 'com.winlator.cmod.MainActivity' winlator-engine/src/main/AndroidManifest.xml; then
  echo "Winlator generic launcher must not be merged into TEW2." >&2
  exit 1
fi
grep -q "id 'com.android.library'" winlator-engine/build.gradle
grep -q "id 'org.jetbrains.kotlin.android'" winlator-engine/build.gradle
grep -q "new File(upstreamApp, 'src/main/java')" winlator-engine/build.gradle
grep -q "new File(upstreamApp, 'src/main/res')" winlator-engine/build.gradle
grep -q "new File(upstreamApp, 'src/main/assets')" winlator-engine/build.gradle
grep -q "include(\":winlator-engine\")" settings.gradle
grep -q "ndkVersion '29.0.14206865'" app/build.gradle
grep -q "ndk;29.0.14206865" .github/workflows/android.yml
grep -q "implementation project(':winlator-engine')" app/build.gradle
grep -q 'android:name=".Tew2WinlatorApplication"' app/src/main/AndroidManifest.xml
grep -q 'UiStrings.install(this)' app/src/main/java/app/tew2/android/Tew2WinlatorApplication.java
grep -q 'ExternalController.initializeBlockedDevices(this)' app/src/main/java/app/tew2/android/Tew2WinlatorApplication.java
grep -q 'WinlatorLogcatLogger.syncAppSession(this)' app/src/main/java/app/tew2/android/Tew2WinlatorApplication.java
grep -q 'Tew2WinlatorApplication' app/src/main/java/app/tew2/android/WinlatorContainerPreflight.java

# Android Library resource IDs are non-final; the upstream Java sources must
# use integer comparisons rather than switch case labels for R.id values.
PATCH_SCRIPT="scripts/patch-winlator-library-res-ids.sh"
CAMERA_PATCH="scripts/patch-winlator-tew2-camera-touch.sh"
test -f "$CAMERA_PATCH"
grep -Fq "bash scripts/patch-winlator-tew2-camera-touch.sh" .github/workflows/android.yml
test -f scripts/patch-winlator-native-graph.sh
grep -Fq "bash scripts/patch-winlator-native-graph.sh" .github/workflows/android.yml
grep -Fq 'proton-11.0-3-arm64ec".equals(identifier)' "$JAVA/core/WineInfo.java"
grep -Fq 'wine.canExecute()' "$JAVA/core/WineInfo.java"
grep -q "ndkVersion '29.0.14206865'" winlator-engine/build.gradle
grep -q "path new File(upstreamApp, 'src/main/cpp/CMakeLists.txt')" winlator-engine/build.gradle
grep -q "abiFilters 'arm64-v8a'" winlator-engine/build.gradle
test -f "$PATCH_SCRIPT"
grep -Fq "bash scripts/patch-winlator-library-res-ids.sh" .github/workflows/android.yml
for source in \
  "$ENGINE/app/src/main/java/com/winlator/cmod/MainActivity.java" \
  "$ENGINE/app/src/main/java/com/winlator/cmod/BigPictureActivity.java"; do
  if grep -q 'case R.id\.' "$source"; then
    echo "Unconverted non-final resource ID switch remains in $source" >&2
    exit 1
  fi
done
grep -q 'int itemId = item.getItemId()' "$ENGINE/app/src/main/java/com/winlator/cmod/MainActivity.java"
grep -q 'checkedId == R.id.rbParallaxOff' "$ENGINE/app/src/main/java/com/winlator/cmod/BigPictureActivity.java"
grep -q 'tew2_camera_touch' "$ENGINE/app/src/main/java/com/winlator/cmod/XServerDisplayActivity.java"
test -f "$ENGINE/app/src/main/java/com/winlator/cmod/widget/Tew2CameraTouchView.java"
grep -q 'finishGesture(false)' "$ENGINE/app/src/main/java/com/winlator/cmod/widget/Tew2CameraTouchView.java"

grep -q 'new Tew2CameraTouchView(' "$ENGINE/app/src/main/java/com/winlator/cmod/XServerDisplayActivity.java"
grep -q 'winHandler.mouseEvent(MouseEventFlags.MOVE, outX, outY, 0)' "$ENGINE/app/src/main/java/com/winlator/cmod/widget/Tew2CameraTouchView.java"
grep -q 'winHandler.mouseEvent(MouseEventFlags.LEFTDOWN, 0, 0, 0)' "$ENGINE/app/src/main/java/com/winlator/cmod/widget/Tew2CameraTouchView.java"
grep -q 'onTap()' app/src/main/java/app/tew2/android/TouchCameraInput.java

grep -q 'TEW2_BUILD_STEAM_RUST' "$ENGINE/app/src/main/cpp/CMakeLists.txt"
grep -q 'TEW2: skipping optional Ludashi Steam Rust client' "$ENGINE/app/src/main/cpp/CMakeLists.txt"
echo "Winlator integration contract verified: TEW2-only launcher, internal XServer manifest, Java entry points, native CMake graph, ARM64 ABI and guarded optional Steam Rust client."
