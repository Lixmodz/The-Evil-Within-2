# TEW2 — XServer migration audit

Date: 2026-12-29

## Scope

This is a source-level audit of the pinned Winlator-Ludashi 5.0 submodule at commit
`ed625d37439038d26e2edd43e2fee7b9c0b98004`. It does not claim runtime integration.

## Findings

- TEW2 `:app` is currently the only Gradle module. Its `settings.gradle` includes
  only `:app`; the Winlator submodule is checked out for reference and static
  checks, not compiled into the APK.
- The upstream XServer display activity is not a standalone Activity that can be
  copied safely. It coordinates a real ContainerManager, ContentsManager,
  XEnvironment, XServerComponent, renderer view, PulseAudio/ALSA, input controls,
  and a fixed shortcut.
- Upstream `XServer` owns a `WinHandler`, but `WinHandler` itself depends on
  `XServerDisplayActivity`, Android input services, preferences, controller
  profiles, and the input-controls subsystem. Importing just these two classes
  would leave unresolved and uninitialized runtime dependencies.
- Upstream `VulkanXServerView` and `XServerRendererView` are part of the
  upstream native renderer and Surface lifecycle. TEW2's existing
  `native_vulkan.cpp` is not a replacement for that renderer.
- Upstream `ContainerManager` resolves its root through `ImageFs.find(context)`,
  creates `home/xuser-<id>`, and activates a container through the `home/xuser`
  symlink. TEW2's current staged Bionic root and user-home layout must be migrated
  before the display activity can safely use them.

## Required migration sequence

1. Select and install one canonical guest ImageFS root using the upstream ImageFs
   contract. Do not write a guessed `.winlator/.img_version` marker.
2. Install/verify the complete guest runtime and metadata expected by the pinned
   Winlator-Ludashi version. Keep the TEW2 Proton 11.0-3 ARM64EC selection explicit;
   do not fall back silently to another Proton build.
3. Create exactly one TEW2 container through the real ContainerManager API and
   verify its generated config, prefix, active-user symlink, and runtime paths.
4. Copy the already validated TEW2 game into that container's real home directory.
   Generate one internal fixed shortcut for the validated `TEW2.exe`; do not expose
   a generic executable or multi-game picker.
5. Migrate the upstream XServer display, XServerComponent, Vulkan renderer,
   JNI/native libraries, and required CMake/NDK build graph as a coordinated unit.
6. Start the environment through the real XServer display lifecycle, then verify
   rendered frames and guest process status.
7. Add the PulseAudio/ALSA Android sink and test guest audio.
8. Attach the TEW2 CameraTouchView to the real display surface and connect its
   relative-delta sink to the initialized XServer/WinHandler. Preserve independent
   left movement and action-button multi-touch.
9. Enable JUGAR only after device testing confirms game launch, rendering, audio,
   and input on the target Android device.

## Explicit non-goals

- Do not create placeholder container JSON, fake ImageFS version markers, or a
  fabricated DISPLAY-ready state.
- Do not call a Wine version probe a game launch test.
- Do not add support for other games or allow user-selected executable paths.
- Do not claim the camera adapter or overlay is live in-game before it is attached
  to the real XServer display and tested.

## Current result

The audit confirms that the next implementation unit is not a small Java bridge:
it is the coordinated Winlator guest/container and XServer/native-renderer
migration. The current TEW2 APK still does not contain a working XServer display
path, so gameplay testing is not yet available and JUGAR must remain disabled.

Winlator-Ludashi is GPL-3.0. Any copied or modified source must retain applicable
notices and satisfy the corresponding-source obligations. Do not bundle proprietary
components without redistribution permission.


## First container-contract implementation

Added `WinlatorContainerPreflight` as a read-only check for the exact upstream
contract: `files/imagefs`, the real `.winlator/.img_version` marker, guest
`usr/bin` and `usr/lib`, and the active `home/xuser` symlink. It rejects the
isolated `imagefs_bionic` root as a substitute and never creates markers,
directories, containers, or symlinks.

`GameFolderInstaller` now fails closed before copying the game. Even if the
ImageFS/HOME preflight passes, it still waits for the real TEW2 ContainerManager
factory and explicit Proton 11.0-3 ARM64EC profile wiring. This intentionally
prevents the current Bionic staging layout from being mistaken for a runnable
Winlator container.

This is a guardrail and contract-verification stage, not container creation.

## Newly verified runtime blockers

- The pinned Winlator-Ludashi 5.0 source declares `WineInfo.MAIN_WINE_VERSION` as
  `proton-11.0-7-arm64ec`, and its upstream ImageFS asset workflow downloads
  Proton 11.0-7 ARM64EC. TEW2's required Proton 11.0-3 is therefore not the
  engine default and must be installed at the exact `imagefs/opt/` path and
  resolved explicitly by `WineInfo`/`ProtonPackageManager`.
- Upstream `ProtonPackageManager.isInstalled()` checks for a non-empty package
  directory below `imagefs/opt/`. TEW2 currently stages its Proton WCP under
  `imagefs_shared/proton` and links it into the separate Bionic image. That is
  not sufficient for the upstream ContainerManager's Wine profile lookup.
- Upstream `ContainerManager.createContainer()` calls its internal
  `extractContainerPatternFile()` before saving the container. A directory and
  a `.container` JSON file written by TEW2 would not replace that extraction.
- The upstream app build also owns the ImageFS archive, Wine resources,
  ContentsManager profiles, Java dependencies, manifest components, JNI and
  native renderer targets. TEW2 currently compiles only its own `:app` module.

## Stronger container preflight

`WinlatorContainerPreflight` now additionally requires the pinned Proton
11.0-3 ARM64EC binary under the canonical Winlator ImageFS, the compiled
`com.winlator.cmod.XServerDisplayActivity` class, and `libvulkan_renderer.so`
inside the APK. This prevents a container from being staged against the
upstream 11.0-7 default or an APK that still lacks the actual display/renderer.
These checks are intentionally read-only; they do not create a container or
claim that the runtime is ready.
## ImageFS version and native-engine preflight hardening

The read-only preflight now checks the `.winlator/.img_version` contents against
the pinned Winlator-Ludashi 5.0 contract (`26`), not merely marker-file presence.
It also requires all three core native libraries in the APK:
`libwinlator.so` (XServer/native connector), `libvulkan_renderer.so` (Vulkan
renderer), and `libfakeinput.so` (input bridge), alongside the compiled
`XServerDisplayActivity` class and the pinned Proton 11.0-3 binary.
A marker with another version, a missing JNI library, or an absent Activity
keeps game staging blocked. These checks do not install the upstream runtime;
they only prevent partial or mismatched packages from being treated as ready.

## Full ImageFS initialization sequence — source verified

The pinned upstream `ImageFsInstaller.installFromAssets()` and
`installFromAssetsSilently()` were inspected directly. A valid Winlator 5.0
ImageFS is not established by unpacking the base Zstandard archive alone.
After extraction, upstream performs all of the following before declaring the
filesystem valid:

1. Installs the OpenGL fallback.
2. Installs its bundled Wine payload.
3. Installs the bundled graphics-driver payloads.
4. Installs the optional Goldberg component.
5. Writes the ImageFS version marker using
   `ImageFs.createImgVersionFile(LATEST_VERSION)`, where the pinned source
   defines `LATEST_VERSION = 26`.
6. Creates the SDL2 compatibility symlink.
7. Resets existing container ImageFS version metadata.

The same upstream routine calls `clearRootDir(rootDir)` before extraction.
It must therefore **not** be called unchanged after TEW2 has staged a Proton
profile, copied game data, or created any persistent container state: it is a
destructive full-root reinstall, not an incremental repair.

### TEW2 implementation requirement

The current TEW2 `WinlatorImageFsBaseInstaller` only downloads, verifies and
extracts the base archive. It intentionally does not write the version marker.
That behavior is correct as a staging step, but it is not a completed
Winlator installation.

The next runtime migration must reproduce the required upstream initialization
steps with pinned and verified inputs, while preserving TEW2's explicit
Proton 11.0-3 ARM64EC profile. It must not silently install or select the
upstream 11.0-7 default, invent a marker, or rerun a destructive root install
over an existing container. The read-only preflight must remain closed until
the complete initialization and native engine are actually present.

This finding is based on the pinned source at
`ed625d37439038d26e2edd43e2fee7b9c0b98004`; it is an implementation contract,
not a claim that these initialization steps are already wired into TEW2.

## Asset and Gradle migration inventory — pinned source

A second pass inspected the pinned upstream app/src/main/assets directory,
res/values/arrays.xml, settings.gradle, and build.gradle.

The engine is not self-contained in its Java sources. Its runtime resource
contract includes (at minimum, depending on enabled features):

- container_pattern_common.tzst and version-specific container-pattern
  archives, used by ContainerManager/WineInfo while constructing prefixes.
- alsa.tzst and pulseaudio.tzst, used by the guest audio stack.
- input_dlls.tzst and the inputcontrols/ assets, required by the input
  subsystem rather than by the launcher overlay alone.
- graphics_driver/ plus resource arrays identifying bundled driver payloads;
  the pinned arrays include turnip27.0.0.
- box64/, wowbox64/, fexcore/, and their environment metadata.
- dxwrapper/, ddrawrapper/, wincomponents/, soundfonts, and related
  configuration assets consumed by the engine's content managers.

The pinned arrays also define graphics/audio driver identifiers, FEXCore
version, input modes, display-resolution variants, and wrapper choices.
A migration that copies only native libraries or Java classes would still
lack data and resources those classes load.

The upstream Gradle settings include a single :app application module.
Its app applies Android application, Kotlin Android, and Kotlin Compose
plugins. TEW2 currently has only its own :app module and its own native
CMake target. Adding the upstream project as a subproject therefore
requires a deliberate module conversion or a maintained engine application
boundary; simply including the submodule is not valid integration.

### Safe next integration boundary

Do not convert the upstream application to a library by changing only the
Android plugin. Before that conversion, resolve and test manifest component
ownership, resource namespace and name collisions, Compose/Kotlin plugin
versions, dependency repository policy, application-only APIs, native target
graph and packaged ABI outputs, and all asset/resource references above.

The next implementation unit is a reproducible engine-module integration
branch with a Gradle compile gate. Until that gate builds the actual upstream
XServer and renderer into the TEW2 APK, the read-only preflight and disabled
JUGAR behavior remain intentional.

## First container-contract implementation

The TEW2 app now includes a fixed WinlatorTew2ContainerFactory. It uses
the pinned upstream ContentsManager and ContainerManager, resolves only
the Proton 11.0-3 ARM64EC profile, and asks the upstream manager to extract
the verified prefixPack.txz. Container creation is invoked on the main
looper because the upstream asynchronous API constructs a default Handler.
The factory reuses only a container whose name and Proton identifier both
match the TEW2 allow-list, then activates its home/xuser alias through
ContainerManager.

GameFolderInstaller now waits for that factory, reruns the read-only
preflight after HOME activation, checks the resolved container path, copies
the selected folder transactionally into
home/xuser-<id>/games/TheEvilWithin2, validates the copied game identity,
and creates the fixed desktop shortcut. The shortcut is not accepted unless
its container ID, active HOME, executable path, and game identity all match.

WinlatorTew2Launcher now contains the guarded Intent bridge to the upstream
XServerDisplayActivity, passing the validated container ID and desktop
shortcut path. The TEW2 launch Intent enables an engine-owned transparent
Tew2CameraTouchView above the touchpad and below the game-control overlay.
Finger drags become relative WinHandler mouse movement, tap gestures become
mouse clicks, cancelled gestures do not click, and sensitivity comes from the
launcher preference. This is source-level integration; touch behavior still
requires device testing.

The home screen keeps JUGAR disabled until renderer startup, audio behavior,
control interaction, and real gameplay have been validated on device. A
successful APK build or an Intent handoff alone is not a gameplay test.


## Non-destructive ImageFS completion

The base ImageFS staging step is now followed by a separate completion
installer. It does not call upstream ImageFsInstaller unchanged because that
installer clears ImageFS and can remove TEW2's separately verified Proton
profile. Instead, the TEW2 completion path verifies the base-stage marker and
Proton profile, installs the upstream Zink fallback and available bundled
Adrenotools drivers, extracts the Wine entries declared by the pinned engine,
creates the SDL2 compatibility link, re-verifies Proton, and only then writes
ImageFS version 26. It also invalidates cached container ImageFS versions.

This operation is intentionally fail-closed: an unrecognized base stage,
failed asset extraction, invalid Proton profile, or failed version-marker
verification prevents container creation and game copying. It never clears
the HOME directory or replaces proton-11.0-3-arm64ec. The APK build validates
the code path, but actual ImageFS initialization and XServer startup still
need to be exercised on the target Android device.


The fixed desktop shortcut also carries a TEW2-specific touch-control profile.
It is cloned from Winlator's PC Gamepad template, retains the left W/A/S/D
movement stick and action buttons, and removes the right mouse-movement stick.
The direct camera surface handles camera drags instead, so the right joystick
is not required. The shortcut validator checks the profile file and confirms
that the right mouse stick is absent before XServer receives the launch.
