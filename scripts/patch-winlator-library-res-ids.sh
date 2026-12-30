#!/usr/bin/env bash
set -euo pipefail

ENGINE="engine/winlator-ludashi"
MAIN="$ENGINE/app/src/main/java/com/winlator/cmod/MainActivity.java"
BIG="$ENGINE/app/src/main/java/com/winlator/cmod/BigPictureActivity.java"

test -f "$MAIN"
test -f "$BIG"

python3 - "$MAIN" "$BIG" <<'PY'
from pathlib import Path
import sys

main_path, big_path = map(Path, sys.argv[1:])

main_old = """        switch (item.getItemId()) {
            case R.id.main_menu_steam:
                com.winlator.cmod.steam.SteamLibrary.showMenu(this);
                break;
            case R.id.main_menu_shortcuts:
                show(ShortcutsFragment.class, ShortcutsFragment::new);
                break;
            case R.id.main_menu_containers:
                show(ContainersFragment.class, ContainersFragment::new);
                break;
            case R.id.main_menu_input_controls:
                show(InputControlsFragment.class, () -> InputControlsFragment.newInstance(selectedProfileId));
                break;
            case R.id.main_menu_file_manager:
                show(FileManagerFragment.class, FileManagerFragment::new);
                break;
            case R.id.main_menu_settings:
                show(SettingsFragment.class, SettingsFragment::new);
                break;
            case R.id.main_menu_about:
                showAboutDialog();
                break;
        }"""
main_new = """        int itemId = item.getItemId();
        if (itemId == R.id.main_menu_steam) {
            com.winlator.cmod.steam.SteamLibrary.showMenu(this);
        } else if (itemId == R.id.main_menu_shortcuts) {
            show(ShortcutsFragment.class, ShortcutsFragment::new);
        } else if (itemId == R.id.main_menu_containers) {
            show(ContainersFragment.class, ContainersFragment::new);
        } else if (itemId == R.id.main_menu_input_controls) {
            show(InputControlsFragment.class, () -> InputControlsFragment.newInstance(selectedProfileId));
        } else if (itemId == R.id.main_menu_file_manager) {
            show(FileManagerFragment.class, FileManagerFragment::new);
        } else if (itemId == R.id.main_menu_settings) {
            show(SettingsFragment.class, SettingsFragment::new);
        } else if (itemId == R.id.main_menu_about) {
            showAboutDialog();
        }"""

big_old = """            switch (checkedId) {
                case R.id.rbParallaxOff:
                    mode = "off";
                    break;
                case R.id.rbParallaxSlow:
                    mode = "slow";
                    break;
                case R.id.rbParallaxFast:
                    mode = "fast";
                    break;
                default:
                    mode = "default";
                    break;
            }"""
big_new = """            if (checkedId == R.id.rbParallaxOff) {
                mode = "off";
            } else if (checkedId == R.id.rbParallaxSlow) {
                mode = "slow";
            } else if (checkedId == R.id.rbParallaxFast) {
                mode = "fast";
            } else {
                mode = "default";
            }"""

def replace_once(path, old, new, label):
    source = path.read_text(encoding="utf-8")
    if new in source:
        print(f"{label}: already patched")
        return
    count = source.count(old)
    if count != 1:
        raise SystemExit(f"{label}: expected exactly one upstream block, found {count}; refusing unsafe patch")
    path.write_text(source.replace(old, new, 1), encoding="utf-8")
    print(f"{label}: patched")

replace_once(main_path, main_old, main_new, "MainActivity")
replace_once(big_path, big_old, big_new, "BigPictureActivity")

for path in (main_path, big_path):
    source = path.read_text(encoding="utf-8")
    if "case R.id." in source:
        raise SystemExit(f"Unconverted R.id switch remains in {path}")
PY
