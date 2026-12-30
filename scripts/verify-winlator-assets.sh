#!/usr/bin/env bash
set -euo pipefail

ENGINE="${1:-engine/winlator-ludashi}"
EXPECTED_COMMIT="ed625d37439038d26e2edd43e2fee7b9c0b98004"

if [[ ! -d "$ENGINE/.git" && ! -f "$ENGINE/.git" ]]; then
  echo "Pinned Winlator submodule is missing: $ENGINE" >&2
  exit 1
fi

actual_commit="$(git -C "$ENGINE" rev-parse HEAD)"
if [[ "$actual_commit" != "$EXPECTED_COMMIT" ]]; then
  echo "Unexpected Winlator source revision: $actual_commit" >&2
  exit 1
fi

# Git blob SHA-1 and byte length are taken from the pinned upstream tree.
# This validates the source payloads, not their runtime extraction.
# Pin the upstream component-tools manifest and build recipe as well. The
# manifest defines the ARM64 helper .so files used by ImageFS/component managers;
# the build recipe defines their verified download source and the Freedreno asset.
verify_source_file() {
  local path="$1" size="$2" blob="$3"
  local tree_blob actual_size actual_blob
  tree_blob="$(git -C "$ENGINE" ls-tree -r HEAD -- "$path" | awk '{print $3}')"
  if [[ "$tree_blob" != "$blob" ]]; then
    echo "Pinned Winlator source mismatch: $path (tree_blob=$tree_blob expected=$blob)" >&2
    exit 1
  fi
  actual_size="$(git -C "$ENGINE" cat-file -s "$blob")"
  actual_blob="$(git -C "$ENGINE" cat-file blob "$blob" | git -C "$ENGINE" hash-object --stdin)"
  if [[ "$actual_size" != "$size" || "$actual_blob" != "$blob" ]]; then
    echo "Winlator source object mismatch: $path (size=$actual_size blob=$actual_blob)" >&2
    exit 1
  fi
}

verify_source_file "app/src/main/scripts/component-tools.json" 1262 "e000a9ef116addbb0d1041ca98a6465d3ccb8492"
verify_source_file "app/build.gradle" 18929 "d628f88ac9a9b363bd3b79002b67c232129baa32"

verify_asset() {
  local path="$1" size="$2" blob="$3"
  local tree_blob actual_size actual_blob
  tree_blob="$(git -C "$ENGINE" ls-tree -r HEAD -- "app/src/main/assets/$path" | awk '{print $3}')"
  if [[ "$tree_blob" != "$blob" ]]; then
    echo "Pinned Winlator tree mismatch: $path (tree_blob=$tree_blob expected=$blob)" >&2
    exit 1
  fi
  actual_size="$(git -C "$ENGINE" cat-file -s "$blob")"
  actual_blob="$(git -C "$ENGINE" cat-file blob "$blob" | git -C "$ENGINE" hash-object --stdin)"
  if [[ "$actual_size" != "$size" || "$actual_blob" != "$blob" ]]; then
    echo "Winlator asset object mismatch: $path (size=$actual_size blob=$actual_blob)" >&2
    exit 1
  fi
}

verify_asset "alsa.tzst" 733182 "a26694b5fa88339be3b19e9ac0dce30a55e82f49"
verify_asset "container_pattern_common.tzst" 40450609 "2286052b730ba47ab5849d40c23d195a3e4d78b4"
verify_asset "input_dlls.tzst" 514355 "f550769c736233995ed876192707544eca9b5ef7"
verify_asset "layers.tzst" 4447187 "9d57736d798be5acbd8f9c88f37615281805269f"
verify_asset "pulseaudio.tzst" 1453965 "32f5052017a4d9a50cbd8769dfded80985d60a9f"
verify_asset "graphics_driver/opengl_zink.tzst" 17499538 "613eef5e5aeafb98033e91e0c5c0227f51b73e01"
verify_asset "graphics_driver/adrenotools-turnip27.0.0.tzst" 2638783 "ec1c276fbed3c947d99593252a584a9256404d7a"
verify_asset "graphics_driver/wrapper.tzst" 679087 "2d52cc755c89e2acbba3464e37eed4f3ef405409"
verify_asset "graphics_driver/extra_libs.tzst" 5182372 "2dab8de6a1a758d219ef7e3f89185209779b402b"
verify_asset "fexcore/fexcore-2611.tzst" 1326084 "b4abe0dc80746157ed8d4f989023ee2192483a84"
verify_asset "box64/box64-0.4.5.tzst" 3557029 "48276c053f29fe05ec2827d20b50e688b54779b7"
verify_asset "wowbox64/wowbox64-0.4.2.tzst" 1015193 "937ec0e57fb13f9f1aa4722cf2e943b9878f2e9c"
verify_asset "wincomponents/direct3d.tzst" 31207067 "ffdeebbd8e371919fac950b229944bfabeab6ae2"
verify_asset "wincomponents/directsound.tzst" 434853 "791a16c80556249f3b6171b11d57335b7972a4a2"
verify_asset "wincomponents/directshow.tzst" 2209278 "9f6e129ac8d22a1adfcfa5c43ef277028efef3e5"
verify_asset "wincomponents/xaudio.tzst" 2329991 "7da1a4d4e1efd6fdf5a1709b2f84e4ef51f90a6d"
verify_asset "wincomponents/vcrun2010.tzst" 1038731 "0c29cb7d9e15da45b521ffe48cd786dd868d3acd"

echo "Pinned Winlator 5.0 archive inventory, ARM64 component-tools manifest, and build download recipe verified."
