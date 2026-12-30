#!/usr/bin/env bash
set -euo pipefail

ENGINE="engine/winlator-ludashi"
SOURCE="$ENGINE/app/src/main/java/com/winlator/cmod/XServerDisplayActivity.java"
test -f "$SOURCE"

python3 - "$SOURCE" <<'PY'
from pathlib import Path
import sys

path = Path(sys.argv[1])
source = path.read_text(encoding="utf-8")
import_line = "import app.tew2.android.CameraTouchView;\n"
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
            CameraTouchView cameraTouchView = new CameraTouchView(this,
                    new app.tew2.android.TouchCameraInput.RelativeMouseSink() {
                        @Override
                        public void onRelativeMove(int dx, int dy) {
                            winHandler.mouseEvent(MouseEventFlags.MOVE, dx, dy, 0);
                        }

                        @Override
                        public void onTap() {
                            winHandler.mouseEvent(MouseEventFlags.LEFTDOWN, 0, 0, 0);
                            winHandler.mouseEvent(MouseEventFlags.LEFTUP, 0, 0, 0);
                        }
                    }, cameraSensitivity);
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

path.write_text(source, encoding="utf-8")
source = path.read_text(encoding="utf-8")
for expected in (
    "import app.tew2.android.CameraTouchView;",
    'getBooleanExtra("tew2_camera_touch", false)',
    "new CameraTouchView(this,",
    "winHandler.mouseEvent(MouseEventFlags.MOVE, dx, dy, 0)",
    "winHandler.mouseEvent(MouseEventFlags.LEFTDOWN, 0, 0, 0)",
    "winHandler.mouseEvent(MouseEventFlags.LEFTUP, 0, 0, 0)",
):
    if expected not in source:
        raise SystemExit("Missing TEW2 camera-touch patch marker: " + expected)
print("TEW2 direct camera-touch overlay: patched")
PY
