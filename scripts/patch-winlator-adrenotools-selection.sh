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
old = """        String actualVersion = "";
        String driverLibrary = drivers.ensureDriverLibrary(adrenoToolsDriverId);
        if (!driverLibrary.isEmpty()) {
            actualVersion = GPUInformation.getStartupVulkanVersion(adrenoToolsDriverId, this,
                    new File(drivers.getDriverPath(adrenoToolsDriverId), driverLibrary));
            if (!actualVersion.isEmpty() && !"Unknown".equals(actualVersion)) {
                drivers.setDriverById(envVars, imageFs, adrenoToolsDriverId);
            }
        }
        if (actualVersion.isEmpty() || "Unknown".equals(actualVersion)) {
            if (!"System".equalsIgnoreCase(adrenoToolsDriverId)) {
                Log.w("GraphicsDriverExtraction", "Using system Vulkan because driver is unavailable: " + adrenoToolsDriverId);
            }
            actualVersion = GPUInformation.getStartupVulkanVersion("System", this, null);
        }"""
new = r"""        String actualVersion = "";
        String driverLibrary = drivers.ensureDriverLibrary(adrenoToolsDriverId);
        if (!driverLibrary.isEmpty()) {
            File selectedLibrary = new File(drivers.getDriverPath(adrenoToolsDriverId), driverLibrary);
            actualVersion = GPUInformation.getStartupVulkanVersion(adrenoToolsDriverId, this, selectedLibrary);
            // The native probe can report Unknown for a valid imported AdrenoTools
            // package. Keep the upstream AdrenoTools loading path and use the
            // package's own Vulkan driverVersion as the API-version fallback.
            if (actualVersion == null || actualVersion.isEmpty() || "Unknown".equals(actualVersion)) {
                String metadataVersion = drivers.getDriverVersion(adrenoToolsDriverId);
                if (metadataVersion != null && metadataVersion.matches("[0-9]+\\.[0-9]+\\.[0-9]+")) {
                    actualVersion = metadataVersion;
                    Log.w("GraphicsDriverExtraction", "Vulkan probe returned Unknown; using validated AdrenoTools metadata for "
                            + adrenoToolsDriverId + ": " + metadataVersion);
                }
            }
            if (actualVersion != null && actualVersion.matches("[0-9]+\\.[0-9]+\\.[0-9]+")) {
                drivers.setDriverById(envVars, imageFs, adrenoToolsDriverId);
                Log.i("GraphicsDriverExtraction", "Selected AdrenoTools driver applied: id=" + adrenoToolsDriverId
                        + ", library=" + driverLibrary + ", Vulkan=" + actualVersion);
            }
        }
        if (actualVersion == null || actualVersion.isEmpty() || "Unknown".equals(actualVersion)
                || !actualVersion.matches("[0-9]+\\.[0-9]+\\.[0-9]+")) {
            if (!"System".equalsIgnoreCase(adrenoToolsDriverId)) {
                Log.e("GraphicsDriverExtraction", "Selected AdrenoTools driver could not be validated; using system Vulkan: "
                        + adrenoToolsDriverId);
            }
            actualVersion = GPUInformation.getStartupVulkanVersion("System", this, null);
        }"""
if old not in source:
    if "Vulkan probe returned Unknown; using validated AdrenoTools metadata" in source:
        print("AdrenoTools metadata fallback already applied")
    else:
        raise SystemExit("Expected upstream Vulkan selection block not found; refusing to patch")
else:
    source = source.replace(old, new, 1)
    path.write_text(source, encoding="utf-8")
PY

grep -Fq 'Vulkan probe returned Unknown; using validated AdrenoTools metadata' "$SOURCE"
grep -Fq 'drivers.setDriverById(envVars, imageFs, adrenoToolsDriverId)' "$SOURCE"
grep -Fq 'Selected AdrenoTools driver applied' "$SOURCE"
echo "Winlator-Ludashi Vulkan selection patched: validated AdrenoTools metadata prevents a false System fallback."
