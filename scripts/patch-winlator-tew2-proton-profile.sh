#!/usr/bin/env bash
set -euo pipefail

ENGINE="engine/winlator-ludashi"
WINE_INFO="$ENGINE/app/src/main/java/com/winlator/cmod/core/WineInfo.java"
test -f "$WINE_INFO"

python3 - "$WINE_INFO" <<'PY'
from pathlib import Path
import sys

path = Path(sys.argv[1])
source = path.read_text(encoding="utf-8")
needle = """        ImageFs imageFs = ImageFs.find(context);
        String path = "";

        Log.d("WineInfo", "Creating WineInfo from identifier " + identifier);
"""
replacement = """        ImageFs imageFs = ImageFs.find(context);
        String path = "";

        Log.d("WineInfo", "Creating WineInfo from identifier " + identifier);

        // TEW2 pins this separately verified ARM64EC Proton build. It is not
        // part of upstream's downloadable package catalog, so resolve it only
        // when its exact identifier and both required files are present.
        if ("proton-11.0-3-arm64ec".equals(identifier)) {
            File tew2Proton = new File(imageFs.getRootDir(), "opt/" + identifier);
            File wine = new File(tew2Proton, "bin/wine");
            File prefixPack = new File(tew2Proton, "prefixPack.txz");
            if (wine.isFile() && prefixPack.isFile() && prefixPack.length() > 0) {
                return new WineInfo("proton", "11.0", "3", "arm64ec", tew2Proton.getPath());
            }
        }
"""
if replacement in source:
    print("WineInfo TEW2 Proton resolver: already patched")
elif source.count(needle) == 1:
    path.write_text(source.replace(needle, replacement, 1), encoding="utf-8")
    print("WineInfo TEW2 Proton resolver: patched")
else:
    raise SystemExit("WineInfo insertion point mismatch; refusing unsafe patch")

source = path.read_text(encoding="utf-8")
if 'if ("proton-11.0-3-arm64ec".equals(identifier))' not in source:
    raise SystemExit("TEW2 Proton resolver missing after patch")
PY
