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

## TEW2 touch camera control — required behavior

The TEW2 control layout must use **direct finger-drag camera control**, not a right virtual joystick:

- A drag gesture in the unobstructed right-side camera area sends relative mouse movement to the guest game. The mapping must use per-event finger deltas, not absolute screen coordinates, so lifting and touching again does not teleport the camera.
- The left movement stick remains independent. The camera drag must work simultaneously with left-stick movement and with on-screen action buttons (multi-touch).
- The right virtual stick must not be the camera's required input and must not emit the game's right-thumb axis for the default TEW2 profile.
- Keep taps/buttons distinct from camera drags: a short tap on a control activates that control; dragging in the camera area rotates the view. Do not capture touches that begin on visible action buttons or the left movement stick.
- Provide a TEW2 camera sensitivity setting with a sensible default and persist it. Clamp values to a safe range and apply changes without restarting the game when the input backend permits.
- Release all held mouse/button states on ACTION_UP, ACTION_CANCEL, focus loss, and display teardown to prevent stuck inputs.
- Verify on device that horizontal and vertical drags rotate the camera, diagonal drags work, multi-touch movement remains responsive, UI buttons still activate, and no cursor movement/teleport is visible in relative mode.

The pinned Winlator-Ludashi source already contains touchpad/touchscreen input plumbing and relative-mouse dispatch in `widget/TouchpadView.java`, plus configurable virtual control elements in `inputcontrols/`. This is a source reference only: those classes are not yet compiled into the TEW2 APK. The dedicated TEW2 camera-drag zone and its touch arbitration still need to be implemented as part of the controlled input-layer migration. Do not mark touch controls complete or enable JUGAR based only on the upstream source existing.

## TEW2 direct-touch camera adapter — first implementation stage

TouchCameraInput is now a TEW2-owned input adapter. It consumes events only when attached to a dedicated camera-touch surface and emits relative (dx, dy) deltas through RelativeMouseSink; it never sends absolute pointer positions or cursor warps. It tracks the initiating pointer ID, waits for touch slop before camera motion, ignores additional pointers for camera tracking, retains fractional sensitivity deltas, and ends cleanly on pointer-up, cancel, or explicit focus/display cancellation.

The launcher now exposes Sensibilidad táctil de cámara (50%, 75%, 100%, 125%, 150%, 200%; default 100%) and writes the clamped value as touchCameraSensitivityPercent in config/game-settings.json.

**Integration boundary:** this commit creates and compiles the mapping adapter, but does not attach it to a running XServer surface or connect RelativeMouseSink to Winlator's WinHandler.mouseEvent(MouseEventFlags.MOVE, dx, dy, 0). The upstream XServer/input layer is still not part of the TEW2 APK. Therefore this is not yet live in-game; do not enable JUGAR. Next integration step is to place a transparent camera region above the game surface but below/around controls, wire the sink to Winlator relative mouse events, and verify simultaneous left-stick/button touches on device.


## TEW2 camera overlay view — surface adapter stage

Added `CameraTouchView`, a transparent Android View that owns `TouchCameraInput`, forwards touch events to its relative-delta sink, exposes live sensitivity updates, and cancels the active gesture when detached from the window. The intended host must layer this view over only the unobstructed camera area, below action controls and outside the left movement-stick bounds. This view is deliberately not inserted into MainActivity: MainActivity is only the launcher screen and there is not yet an XServer display Activity/Surface in the TEW2 APK to host the overlay. Likewise, the sink is not yet backed by Winlator's live `XServer.getWinHandler().mouseEvent(MouseEventFlags.MOVE, dx, dy, 0)`; that requires the XServer/WinHandler runtime migration. This stage is a real reusable overlay component, not a claim of working in-game camera control.
