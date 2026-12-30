#!/usr/bin/env bash
set -euo pipefail

ENGINE="engine/winlator-ludashi"
SOURCE="$ENGINE/app/src/main/java/com/winlator/cmod/XServerDisplayActivity.java"
CAMERA="$ENGINE/app/src/main/java/com/winlator/cmod/widget/Tew2CameraTouchView.java"
FILE_UTILS="$ENGINE/app/src/main/java/com/winlator/cmod/core/FileUtils.java"
test -f "$SOURCE"

python3 - "$SOURCE" "$CAMERA" <<'PY'
from pathlib import Path
import sys

path = Path(sys.argv[1])
camera_path = Path(sys.argv[2])
source = path.read_text(encoding="utf-8")
file_utils_path = Path(sys.argv[1]).parent / "core" / "FileUtils.java"
file_utils = file_utils_path.read_text(encoding="utf-8")
old_dirname = "        int index = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\\\'));\n        return path.substring(0, index);"
new_dirname = "        int index = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\\\'));\n        // A bare executable name has no parent separator; use current directory.\n        if (index < 0) return \".\";\n        return path.substring(0, index);"
if new_dirname not in file_utils:
    if old_dirname not in file_utils:
        raise SystemExit("FileUtils.getDirname patch point mismatch")
    file_utils = file_utils.replace(old_dirname, new_dirname, 1)
    file_utils_path.write_text(file_utils, encoding="utf-8")

camera_source = """package com.winlator.cmod.widget;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

import com.winlator.cmod.winhandler.MouseEventFlags;
import com.winlator.cmod.winhandler.WinHandler;

/** TEW2-only direct finger camera input layered below the game control overlay. */
public final class Tew2CameraTouchView extends View {
    private final WinHandler winHandler;
    private final float touchSlop;
    private int sensitivityPercent;
    private int activePointerId = MotionEvent.INVALID_POINTER_ID;
    private float lastX, lastY, pendingX, pendingY, fractionalX, fractionalY;
    private boolean active, dragging;

    public Tew2CameraTouchView(Context context, WinHandler winHandler, int sensitivityPercent) {
        super(context);
        if (winHandler == null) throw new IllegalArgumentException("winHandler cannot be null");
        this.winHandler = winHandler;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setSensitivityPercent(sensitivityPercent);
        setBackgroundColor(0x00000000);
        setClickable(true);
        setFocusable(false);
        setContentDescription("TEW2 direct camera touch");
    }

    public void setSensitivityPercent(int value) {
        sensitivityPercent = Math.max(25, Math.min(300, value));
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event == null) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                int index = event.getActionIndex();
                activePointerId = event.getPointerId(index);
                lastX = event.getX(index);
                lastY = event.getY(index);
                pendingX = pendingY = fractionalX = fractionalY = 0f;
                dragging = false;
                active = true;
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                return active;
            case MotionEvent.ACTION_MOVE: {
                if (!active) return false;
                int index = event.findPointerIndex(activePointerId);
                if (index < 0) {
                    finishGesture(false);
                    return true;
                }
                float x = event.getX(index);
                float y = event.getY(index);
                pendingX += x - lastX;
                pendingY += y - lastY;
                lastX = x;
                lastY = y;
                if (!dragging && Math.hypot(pendingX, pendingY) >= touchSlop) dragging = true;
                if (dragging) {
                    dispatchRelative(pendingX, pendingY);
                    pendingX = pendingY = 0f;
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                int index = event.getActionIndex();
                if (active && event.getPointerId(index) == activePointerId) finishGesture(false);
                return active;
            }
            case MotionEvent.ACTION_UP:
                if (active) finishGesture(true);
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (active) finishGesture(false);
                return true;
            default:
                return active;
        }
    }

    private void dispatchRelative(float dx, float dy) {
        float scale = sensitivityPercent / 100.0f;
        float scaledX = dx * scale + fractionalX;
        float scaledY = dy * scale + fractionalY;
        int outX = Math.round(scaledX);
        int outY = Math.round(scaledY);
        fractionalX = scaledX - outX;
        fractionalY = scaledY - outY;
        if (outX != 0 || outY != 0) winHandler.mouseEvent(MouseEventFlags.MOVE, outX, outY, 0);
    }

    private void finishGesture(boolean allowTap) {
        boolean tap = allowTap && !dragging;
        active = false;
        dragging = false;
        activePointerId = MotionEvent.INVALID_POINTER_ID;
        pendingX = pendingY = fractionalX = fractionalY = 0f;
        if (tap) {
            winHandler.mouseEvent(MouseEventFlags.LEFTDOWN, 0, 0, 0);
            winHandler.mouseEvent(MouseEventFlags.LEFTUP, 0, 0, 0);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        finishGesture(false);
        super.onDetachedFromWindow();
    }
}
"""
camera_path.parent.mkdir(parents=True, exist_ok=True)
camera_path.write_text(camera_source, encoding="utf-8")

import_line = "import com.winlator.cmod.widget.Tew2CameraTouchView;\n"
if import_line not in source:
    marker = "package com.winlator.cmod;\n"
    if source.count(marker) != 1:
        raise SystemExit("XServerDisplayActivity package marker mismatch")
    source = source.replace(marker, marker + "\n" + import_line, 1)

needle = """        rootView.addView(touchpadView);
        touchpadView.requestFocus();

        inputControlsView = new InputControlsView(this, timeoutHandler, hideControlsRunnable);"""
replacement = """        rootView.addView(touchpadView);
        touchpadView.requestFocus();

        // TEW2-only direct camera drag surface. The control overlay is added
        // after this view, so its left stick/buttons retain touch priority.
        if (getIntent().getBooleanExtra("tew2_camera_touch", false)) {
            String rawSensitivity = getSharedPreferences("tew2_settings", MODE_PRIVATE)
                    .getString("touchCameraSensitivity", "100%");
            int cameraSensitivity = 100;
            try {
                cameraSensitivity = Integer.parseInt(rawSensitivity.replace("%", "").trim());
            } catch (NumberFormatException ignored) { }
            cameraSensitivity = Math.max(25, Math.min(300, cameraSensitivity));
            Tew2CameraTouchView cameraTouchView = new Tew2CameraTouchView(
                    this, winHandler, cameraSensitivity);
            rootView.addView(cameraTouchView, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
        }

        inputControlsView = new InputControlsView(this, timeoutHandler, hideControlsRunnable);"""

if replacement not in source:
    count = source.count(needle)
    if count != 1:
        raise SystemExit(f"XServer touch overlay insertion point mismatch: {count}")
    source = source.replace(needle, replacement, 1)

# TEW2 hides the pointer and disables Winlator's four-finger/back sidebar routes.
old_sidebar = """        touchpadView.setFourFingersTapCallback(() -> {
            if (!drawerLayout.isDrawerOpen(GravityCompat.START))
                drawerLayout.openDrawer(GravityCompat.START);
        });"""
new_sidebar = """        if (!getIntent().getBooleanExtra(\"tew2_disable_sidebar\", false)) {
            touchpadView.setFourFingersTapCallback(() -> {
                if (!drawerLayout.isDrawerOpen(GravityCompat.START))
                    drawerLayout.openDrawer(GravityCompat.START);
            });
        }"""
if new_sidebar not in source:
    if source.count(old_sidebar) != 1:
        raise SystemExit("XServer four-finger sidebar patch point mismatch")
    source = source.replace(old_sidebar, new_sidebar, 1)

old_back = """    public void onBackPressed() {
        if (environment != null) {"""
new_back = """    public void onBackPressed() {
        if (getIntent().getBooleanExtra(\"tew2_disable_sidebar\", false)) {
            moveTaskToBack(true);
            return;
        }
        if (environment != null) {"""
if new_back not in source:
    if source.count(old_back) != 1:
        raise SystemExit("XServer Back-key sidebar patch point mismatch")
    source = source.replace(old_back, new_back, 1)

old_cursor = '            isCursorHidden = shortcut.getExtra("hideCursor").equals("1");'
new_cursor = '''            isCursorHidden = shortcut.getExtra("hideCursor").equals("1")
                    || getIntent().getBooleanExtra("tew2_hide_cursor", false);'''
if new_cursor not in source:
    if source.count(old_cursor) != 1:
        raise SystemExit("XServer cursor visibility patch point mismatch")
    source = source.replace(old_cursor, new_cursor, 1)

path.write_text(source, encoding="utf-8")
source = path.read_text(encoding="utf-8")
for expected in (
    "import com.winlator.cmod.widget.Tew2CameraTouchView;",
    'getBooleanExtra("tew2_camera_touch", false)',
    "new Tew2CameraTouchView(",
):
    if expected not in source:
        raise SystemExit("Missing TEW2 camera-touch patch marker: " + expected)

for expected in (
    "winHandler.mouseEvent(MouseEventFlags.MOVE, outX, outY, 0)",
    "winHandler.mouseEvent(MouseEventFlags.LEFTDOWN, 0, 0, 0)",
    "winHandler.mouseEvent(MouseEventFlags.LEFTUP, 0, 0, 0)",
):
    if expected not in camera_source:
        raise SystemExit("Missing TEW2 camera input marker: " + expected)
patched_file_utils = file_utils_path.read_text(encoding="utf-8")
if 'if (index < 0) return ".";' not in patched_file_utils:
    raise SystemExit("FileUtils.getDirname fallback was not applied")
launcher_path = Path(sys.argv[1]).parent / "xenvironment" / "components" / "GuestProgramLauncherComponent.java"
launcher = launcher_path.read_text(encoding="utf-8")
old_versions = """        if (shortcut != null) {
            wowbox64Version = shortcut.getExtra("box64Version", shortcut.container.getBox64Version());
            fexcoreVersion = shortcut.getExtra("fexcoreVersion", shortcut.container.getFEXCoreVersion());
        }

        Log.d("GuestProgramLauncherComponent", "box64Version in use: " + wowbox64Version);"""
new_versions = """        if (shortcut != null) {
            wowbox64Version = shortcut.getExtra("box64Version", shortcut.container.getBox64Version());
            fexcoreVersion = shortcut.getExtra("fexcoreVersion", shortcut.container.getFEXCoreVersion());
        }

        // ARM64EC containers may not have legacy emulator versions saved yet.
        if (wowbox64Version == null || wowbox64Version.isEmpty())
            wowbox64Version = com.winlator.cmod.core.DefaultVersion.WOWBOX64;
        if (fexcoreVersion == null || fexcoreVersion.isEmpty())
            fexcoreVersion = com.winlator.cmod.core.DefaultVersion.FEXCORE;

        Log.d("GuestProgramLauncherComponent", "box64Version in use: " + wowbox64Version);"""
if new_versions not in launcher:
    if old_versions not in launcher:
        raise SystemExit("GuestProgramLauncherComponent runtime-version patch point mismatch")
    launcher = launcher.replace(old_versions, new_versions, 1)
    launcher_path.write_text(launcher, encoding="utf-8")
patched_launcher = launcher_path.read_text(encoding="utf-8")
if "wowbox64Version = com.winlator.cmod.core.DefaultVersion.WOWBOX64;" not in patched_launcher:
    raise SystemExit("WOWBox64 default fallback was not applied")
if "fexcoreVersion = com.winlator.cmod.core.DefaultVersion.FEXCORE;" not in patched_launcher:
    raise SystemExit("FEXCore default fallback was not applied")
print("TEW2 camera-touch, safe dirname, and ARM64EC runtime defaults: patched")
PY
