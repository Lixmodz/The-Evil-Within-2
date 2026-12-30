#!/usr/bin/env bash
set -euo pipefail

ENGINE="engine/winlator-ludashi"
CMAKE="$ENGINE/app/src/main/cpp/CMakeLists.txt"
test -f "$CMAKE"

python3 - "$CMAKE" <<'PY'
from pathlib import Path
import sys

path = Path(sys.argv[1])
text = path.read_text()
option = 'option(TEW2_BUILD_STEAM_RUST "Build the optional Ludashi Steam Rust client" OFF)\n'
block = '''add_subdirectory(ludashi-steam-client)
add_dependencies(winlator ludashisteam_rust_build)
# Package the optional backend through a separate native target. The emulator core
# must not load Steam as a DT_NEEDED dependency when the feature is disabled.
add_library(steam_optional SHARED steam_optional.c)
target_link_options(steam_optional PRIVATE "-Wl,--no-as-needed")
target_link_libraries(steam_optional ludashisteam)
add_dependencies(steam_optional ludashisteam_rust_build)'''
wrapped = '''if(TEW2_BUILD_STEAM_RUST)
    add_subdirectory(ludashi-steam-client)
    add_dependencies(winlator ludashisteam_rust_build)
    # Package the optional backend only when explicitly requested.
    add_library(steam_optional SHARED steam_optional.c)
    target_link_options(steam_optional PRIVATE "-Wl,--no-as-needed")
    target_link_libraries(steam_optional ludashisteam)
    add_dependencies(steam_optional ludashisteam_rust_build)
else()
    message(STATUS "TEW2: skipping optional Ludashi Steam Rust client")
endif()'''

if option in text:
    if wrapped not in text:
        raise SystemExit("TEW2 Steam option exists but guarded block does not match; refusing to guess")
elif block in text:
    text = text.replace(block, wrapped)
    text = text.replace("project(Winlator)\n", "project(Winlator)\n\n" + option, 1)
else:
    raise SystemExit("Expected upstream Steam Rust block not found; refusing to patch")
path.write_text(text)
PY

grep -Fq 'option(TEW2_BUILD_STEAM_RUST' "$CMAKE"
grep -Fq 'if(TEW2_BUILD_STEAM_RUST)' "$CMAKE"
grep -Fq 'TEW2: skipping optional Ludashi Steam Rust client' "$CMAKE"
if grep -Fq 'add_subdirectory(ludashi-steam-client)' "$CMAKE" && ! grep -Fq 'if(TEW2_BUILD_STEAM_RUST)' "$CMAKE"; then
  echo "Steam Rust subdirectory is not guarded" >&2
  exit 1
fi
echo "Winlator native graph patched: optional Steam Rust build is disabled for TEW2."
