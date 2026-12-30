#!/usr/bin/env bash
set -euo pipefail
ENGINE="engine/winlator-ludashi/app/src/main"
JAVA="$ENGINE/java/com/winlator/cmod/core/PreloaderDialog.java"
LAYOUT="$ENGINE/res/layout/preloader_dialog.xml"
test -f "$JAVA"
test -f "$LAYOUT"
python3 - "$JAVA" "$LAYOUT" <<'PY'
from pathlib import Path
import sys
java_path, layout_path = map(Path, sys.argv[1:])
java = java_path.read_text(encoding="utf-8")
layout = layout_path.read_text(encoding="utf-8")

if "R.id.LaunchCorner" not in java:
    old = '        View loadingPanel = dialog.findViewById(R.id.LoadingPanel);\n        ImageView artworkView = dialog.findViewById(R.id.LaunchArtwork);'
    new = '        View loadingPanel = dialog.findViewById(R.id.LoadingPanel);\n        View launchCorner = dialog.findViewById(R.id.LaunchCorner);\n        TextView launchCornerTitle = dialog.findViewById(R.id.LaunchCornerTitle);\n        ImageView artworkView = dialog.findViewById(R.id.LaunchArtwork);'
    if old not in java: raise SystemExit("Preloader launch view anchor missing")
    java = java.replace(old, new, 1)
    old = '        loadingPanel.setVisibility(View.GONE);\n        launchInfo.setVisibility(View.VISIBLE);\n        launchProgress.setVisibility(View.VISIBLE);'
    new = '        loadingPanel.setVisibility(View.GONE);\n        launchInfo.setVisibility(View.GONE);\n        launchProgress.setVisibility(View.GONE);\n        launchCornerTitle.setText(resolveLaunchTitle());\n        launchCorner.setVisibility(View.VISIBLE);'
    if old not in java: raise SystemExit("Preloader launch visibility anchor missing")
    java = java.replace(old, new, 1)
    old = '        View loadingPanel = dialog.findViewById(R.id.LoadingPanel);\n        View launchProgress = dialog.findViewById(R.id.LaunchProgress);'
    new = '        View loadingPanel = dialog.findViewById(R.id.LoadingPanel);\n        View launchCorner = dialog.findViewById(R.id.LaunchCorner);\n        View launchProgress = dialog.findViewById(R.id.LaunchProgress);'
    if old not in java: raise SystemExit("Preloader standard view anchor missing")
    java = java.replace(old, new, 1)
    old = '        launchInfo.setVisibility(View.GONE);\n        launchProgress.setVisibility(View.GONE);'
    new = '        launchInfo.setVisibility(View.GONE);\n        launchCorner.setVisibility(View.GONE);\n        launchProgress.setVisibility(View.GONE);'
    if old not in java: raise SystemExit("Preloader standard visibility anchor missing")
    java = java.replace(old, new, 1)

if 'android:id="@+id/LaunchCorner"' not in layout:
    anchor = '    <LinearLayout\n        android:id="@+id/LaunchInfo"'
    block = '''    <LinearLayout
        android:id="@+id/LaunchCorner"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_gravity="top|end"
        android:layout_marginTop="22dp"
        android:layout_marginEnd="24dp"
        android:gravity="center_vertical"
        android:orientation="horizontal"
        android:paddingStart="16dp"
        android:paddingTop="10dp"
        android:paddingEnd="16dp"
        android:paddingBottom="10dp"
        android:background="@drawable/loading_panel_amoled"
        android:visibility="gone">

        <TextView
            android:id="@+id/LaunchCornerTitle"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:maxWidth="220dp"
            android:ellipsize="end"
            android:maxLines="1"
            android:text="The Evil Within 2"
            android:textColor="#FFFFFFFF"
            android:textSize="15sp"
            android:textStyle="bold" />

        <com.google.android.material.progressindicator.CircularProgressIndicator
            android:layout_width="24dp"
            android:layout_height="24dp"
            android:layout_marginStart="12dp"
            android:indeterminate="true"
            app:indicatorColor="#FFE6D6B8"
            app:indicatorSize="24dp"
            app:trackColor="#334046"
            app:trackThickness="3dp" />
    </LinearLayout>

'''
    if anchor not in layout: raise SystemExit("Preloader layout insertion anchor missing")
    layout = layout.replace(anchor, block + anchor, 1)

java_path.write_text(java, encoding="utf-8")
layout_path.write_text(layout, encoding="utf-8")
PY
grep -q 'launchCorner.setVisibility(View.VISIBLE)' "$JAVA"
grep -q 'android:id="@+id/LaunchCorner"' "$LAYOUT"
echo "TEW2 launch corner title and animated spinner installed."
