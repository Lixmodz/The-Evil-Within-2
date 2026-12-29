# Winlator engine integration — verified status

## Scope

This launcher accepts **The Evil Within 2 (2017) only**. The Winlator Ludashi 5.0 source is an engine dependency, not a second game launcher. Do not expose Winlator's generic library, container picker, storefronts, or multi-game workflow in this app.

Pinned upstream source:
- Repository: https://github.com/StevenMXZ/Winlator-Ludashi
- Tag: 5.0
- Commit: ed625d37439038d26e2edd43e2fee7b9c0b98004
- License: GPL-3.0; preserve license and notices and provide corresponding source for distributed modifications.

## Verified architecture

The upstream project is a complete Android application, not a standalone Java library:
- Android application plugin, Kotlin Android and Kotlin Compose plugins.
- Its manifest declares `com.winlator.cmod.WinlatorApplication`, a large set of activities, services, permissions, themes and resources.
- `XServerDisplayActivity` depends on the Winlator container, X server, Vulkan renderer, input-controls, audio, process, Wine, and guest-environment packages.
- Native CMake builds the `winlator` JNI library and other targets; it depends on OpenXR, Adreno tools, Vulkan/EGL/GLES and shader build inputs.
- The screen activity starts and coordinates XServer, PulseAudio/ALSA, shared-memory and guest-program components. Copying the activity alone cannot provide a working display or audio path.

## Current TEW2 launcher status

The TEW2 app remains a separate Android application module with its own manifest, Java activity, CMake file and Bionic runtime preparation. The pinned Winlator repository is currently a Git submodule used by CI source checks; its Java/Kotlin/native sources are **not yet compiled into the TEW2 APK**.

The existing runtime coordinator installs Proton 11.0-3 ARM64EC, DXVK 2.6.1, FEXCore and the Bionic image filesystem. The prefix probe is diagnostic only. It does not launch the game or create an Android display, input, or audio session.

## Required integration sequence

1. Keep the exclusive TEW2 folder validator in front of all installation and launch actions.
2. Port or adapt the minimum upstream application foundation required by the display activity: Application initialization, resources/themes, container and environment classes, X connector/server, renderer views, JNI libraries, input controls, PulseAudio/ALSA, and guest launcher.
3. Resolve Gradle plugin/dependency versions and native build requirements without replacing the pinned TEW2 Proton 11.0-3 ARM64EC, DXVK 2.6.1 or FEXCore runtime.
4. Replace generic container/game selection with one fixed TEW2 launch configuration and the validated local game directory.
5. Start XServer and audio components and wait for explicit readiness signals before constructing the Bionic Wine process environment. Never set `DISPLAY=:0` as a substitute for starting a server.
6. Wire touch/controller input and surface lifecycle; route the fixed executable `TEW2.exe` through the configured Proton/FEX/DXVK environment.
7. Add CI checks and instrumentation/logging for process start, window creation, rendering, input and audio.
8. Enable JUGAR only after the complete launch path is implemented and verified on a real Android device.

## Safety gates

- Do not enable JUGAR merely because packages extracted or Wine `--version` returned output.
- Do not claim successful gameplay until a real device test confirms display, input and audio.
- Do not bundle proprietary components such as `libredirect.so` without redistribution permission.
- Keep upstream GPL-3.0 notices and publish corresponding modified source as required.
- Keep the game identity check exclusive; a folder with another game's files must be rejected.
