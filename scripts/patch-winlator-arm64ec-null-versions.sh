#!/usr/bin/env bash
set -euo pipefail
ENGINE="engine/winlator-ludashi"
FILE="$ENGINE/app/src/main/java/com/winlator/cmod/xenvironment/components/GuestProgramLauncherComponent.java"
test -f "$FILE"
python3 - "$FILE" <<'PY'
from pathlib import Path
import sys
p = Path(sys.argv[1])
s = p.read_text()
needle = """        if (shortcut != null) {
            wowbox64Version = shortcut.getExtra("box64Version", shortcut.container.getBox64Version());
            fexcoreVersion = shortcut.getExtra("fexcoreVersion", shortcut.container.getFEXCoreVersion());
        }

        Log.d("GuestProgramLauncherComponent", "box64Version in use: " + wowbox64Version);"""
replacement = """        if (shortcut != null) {
            wowbox64Version = shortcut.getExtra("box64Version", shortcut.container.getBox64Version());
            fexcoreVersion = shortcut.getExtra("fexcoreVersion", shortcut.container.getFEXCoreVersion());
        }

        // Older or partially initialized ARM64EC containers may not persist these versions.
        // Use Winlator's own supported defaults rather than passing null to runtime resolution.
        if (wowbox64Version == null || wowbox64Version.isEmpty())
            wowbox64Version = com.winlator.cmod.core.DefaultVersion.WOWBOX64;
        if (fexcoreVersion == null || fexcoreVersion.isEmpty())
            fexcoreVersion = com.winlator.cmod.core.DefaultVersion.FEXCORE;

        Log.d("GuestProgramLauncherComponent", "box64Version in use: " + wowbox64Version);"""
if s.count(needle) != 1:
    raise SystemExit("Expected ARM64EC version block not found exactly once; refusing unsafe patch.")
p.write_text(s.replace(needle, replacement))
PY
grep -q 'DefaultVersion.WOWBOX64' "$FILE"
grep -q 'DefaultVersion.FEXCORE' "$FILE"
echo "Applied null-safe Winlator ARM64EC runtime version defaults."
