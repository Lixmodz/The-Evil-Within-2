# The Evil Within 2 Android — Engine integration decision

Date: 2026-12-29

## Goal

Keep this repository as a single-game launcher for the user's legally obtained PC copy of The Evil Within 2. The launcher must not claim that the game is playable until the complete runtime, graphics, input, and audio path has been exercised on a device.

## Upstream engine review

Reviewed the public GPL-3.0 project `StevenMXZ/Winlator-Ludashi`, branch `5.0`, including:

- `app/src/main/java/com/winlator/cmod/XServerDisplayActivity.java`
- `app/src/main/java/com/winlator/cmod/widget/VulkanXServerView.java`
- `app/src/main/java/com/winlator/cmod/widget/XServerRendererView.java`
- `app/src/main/java/com/winlator/cmod/xserver/`
- `app/src/main/java/com/winlator/cmod/xenvironment/components/XServerComponent.java`
- `app/src/main/java/com/winlator/cmod/xenvironment/components/PulseAudioComponent.java`
- `app/src/main/java/com/winlator/cmod/inputcontrols/`
- `app/src/main/cpp/winlator/renderer/`
- `app/src/main/cpp/ludashix11/`

The inspected upstream tree contains hundreds of Java files and a substantial native renderer/X-server implementation. Its Gradle build also configures Kotlin/Compose, a newer NDK, CMake, generated runtime assets, native component tools, and audio assets. The renderer is not a self-contained JNI file that can be copied into this small launcher.

Winlator Ludashi 5.1 release notes describe a newer X++ native X-server backend, DisplayX presentation, and updated PulseAudio/Oboe support. The public repository's default branch at the time of review is `5.0`; do not silently assume the 5.1 release notes mean the branch source has already been updated to 5.1.

## Decision

Do not attempt a partial copy of `VulkanRenderer`, `XServerDisplayActivity`, or the PulseAudio component. They depend on a coordinated runtime:

1. X11 protocol server and socket/epoll transport.
2. Renderer view and Vulkan/EGL native renderer.
3. JNI/native libraries and Android Surface lifecycle.
4. Guest environment and Wine process launcher.
5. Input routing, touch overlay, and gamepad mappings.
6. PulseAudio daemon, Android audio sink, and guest audio modules.
7. ImageFS/container paths, environment variables, and runtime component layout.

A partial transplant could compile while still failing to display or control the game.

## Integration route

Use Winlator Ludashi as the reference engine/base architecture and adapt it into a dedicated TEW2 launcher, rather than inventing a new X-server/audio stack. Preserve the single-game experience:

- User selects only the game directory.
- Validate `TEW2.exe`, `base/`, and PKR archives.
- Keep Proton, FEXCore, and DXVK versions pinned and verified.
- Configure one game profile automatically.
- Launch through the upstream guest-program/runtime path and its X-server display activity.
- Keep graphics, controls, and audio settings in the TEW2-specific UI.
- Keep JUGAR disabled until a device test verifies process start, rendered frames, input, and audio.

The current custom Bionic imageFS/prefix layout must be reconciled with the upstream Container/ImageFs model before wiring the launcher to XServerDisplayActivity. Do not mix the two path conventions or overwrite the existing glibc imageFS.

## Licensing and packaging

Winlator Ludashi is GPL-3.0. If source files are copied or modified, retain copyright and license notices, provide corresponding source and modifications as required by GPL-3.0, and include applicable third-party notices. Do not copy proprietary components or redistribute assets whose licenses do not permit it. This integration note does not vendor upstream code or binaries.

## Current status

- Runtime package download/extraction and game-folder staging exist in this repository.
- Wine version probe and prefix activation are diagnostic/staging steps, not proof of game execution.
- There is no complete X-server display path, native game renderer, gamepad/touch routing, or Android audio bridge in this repository yet.
- No actual TEW2 launch has been validated on the POCO F7 Ultra.
- JUGAR must remain blocked.
