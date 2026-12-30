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


## Newly verified build blockers (upstream tag 5.0)

The upstream Gradle/native configuration was inspected directly:
- Winlator's `app/build.gradle` applies the Android **application** plugin and declares namespace `com.winlator.cmod`; it is not configured as an Android library module.
- Its manifest names `com.winlator.cmod.WinlatorApplication` and declares a large app-specific component graph. Adding only `XServerDisplayActivity.java` to this project would leave unresolved classes and manifest components.
- Upstream pins NDK `29.0.14206865`; this launcher workflow currently provisions NDK `27.2.12479018`. A native integration must deliberately align the toolchain rather than silently compiling against a different NDK.
- The CMake project builds OpenXR, Adreno tools, ZeroFG, X connector, EGL/Vulkan renderers, shader headers via `glslangValidator`, and additional JNI libraries. It is not satisfied by copying one CMake target declaration.
- Upstream requires additional Java/Kotlin dependencies, native sources, generated/bundled assets, and a minimum SDK of 28. The current launcher has a lower minimum SDK and its own namespace/manifest/resources.
- Upstream Gradle also has pre-build download tasks for ImageFS, Proton, component tools, and Freedreno. Those defaults must not override this project's pinned Proton 11.0-3 ARM64EC, DXVK 2.6.1 and FEXCore configuration.

## Integration decision

Do not include the upstream `:app` as a normal subproject or copy its display activity in isolation. The safe next implementation is a controlled migration of the required Winlator foundation into the TEW2 app, with a TEW2-only launch adapter and explicit dependency/resource/native-library inventory. Build it in isolated commits and keep the current launcher buildable at every stage. The generic Winlator launcher and multi-game selection must never become user-accessible.


## Confirmed Winlator launch contract (source audit, tag 5.0)

The display activity's launch path was traced through the pinned source, not inferred from its class name:

1. `XServerDisplayActivity.onCreate()` reads `container_id` and `shortcut_path` from its Intent, resolves the container through `ContainerManager`, activates that container, and creates a `Shortcut` when a shortcut path is supplied.
2. The activity configures the guest command as `wine explorer /desktop=shell,<screen-size> <start-command>`.
3. `getWineStartCommand()` uses `shortcut.path` to form the executable's working directory and filename. If no shortcut is provided, it falls back to `"wfm.exe"` (the file manager), not the requested game.
4. The activity creates `XEnvironment`, adds shared-memory and X server components, optionally adds PulseAudio or ALSA, adds `GuestProgramLauncherComponent`, and calls `startEnvironmentComponents()`.
5. The guest launcher starts the configured Wine command; the activity's window listener closes the loading UI when an application window is presented.

### TEW2-only integration requirements derived from that contract

- A plain Intent to `XServerDisplayActivity` with only a path to `TEW2.exe` is insufficient. The upstream activity expects a valid Winlator container and a shortcut record/file.
- The TEW2 app must create or adapt a single fixed container profile and a single fixed shortcut for the validated installed game. It must not expose container creation, generic shortcuts, desktop browsing, or other executable selection to the user.
- The shortcut target must resolve to the installed copy of `TEW2.exe`; its working directory must be the same game root so `base/`, `patch/`, and `virtualtextures/` resolve correctly.
- Startup must explicitly verify that the display server and chosen audio backend have started before reporting launch readiness. Merely calling `startEnvironmentComponents()` is not proof that a game window has appeared or that audio is audible.
- The existing TEW2 app currently has none of the Winlator activity/container/shortcut graph compiled into it. This is a source-level launch contract for the migration, not an implemented launch feature.

Do not enable the TEW2 JUGAR button based on a container record, successful Wine version probe, or process PID alone. A real TEW2 application window plus working input and audio on the target device remain required acceptance checks.


## Container and fixed-shortcut data model (verified against pinned source)

The next adapter must respect the actual Winlator persistence model:

- `ContainerManager` locates its home directory below `ImageFs.find(context).getRootDir()/home`, loads directories named `xuser-<id>`, and reads each container's `.container` JSON file. The current ID allocator chooses the next free positive integer.
- A container's desktop directory is `.wine/drive_c/users/xuser/Desktop/` below that container root. The shortcut manager discovers `.desktop` files there.
- `Shortcut(Container, File)` parses the desktop entry's `Exec` and `Name` fields. Its `path` is derived from the executable command; the display activity later uses this path to build the Wine start command.
- `Shortcut.saveData()` preserves the desktop-entry section, writes optional `[Extra Data]`, and preserves a `container_id:<id>` metadata line when one exists. The display activity can also receive `container_id` and `shortcut_path` as Intent extras.
- `ContainerManager.createContainerAsync()` delegates to a private `createContainer()` routine. That routine does more than make a directory: it resolves the selected Wine profile through `ContentsManager`, extracts the container pattern/prefix, saves the container config, and registers it in memory. A manually created empty `xuser-1` directory plus a JSON file is therefore not a valid substitute.

### Adapter implementation constraints

1. Do not hand-write a fake container folder or shortcut and assume it is launchable. The adapter must use the upstream creation/extraction lifecycle, or port an equivalent lifecycle with explicit tests for every required file and setting.
2. The upstream `ContainerManager` creation method is private and requires a `ContentsManager`; this TEW2 app does not currently compile either class. The migration must first include the compatible contents/profile/imagefs foundation or implement a narrowly scoped TEW2 container factory that reproduces the required extraction and initialization semantics.
3. The fixed desktop entry must point only to the installed `TEW2.exe`, use the installed game directory as its working directory, and live only in the one TEW2 container's desktop directory. Reject a missing, stale, out-of-root, or non-TEW2 target immediately before launch.
4. Construct the launch Intent internally with the resolved container ID, exact shortcut file path, and fixed shortcut name. Never accept those values from user input or expose a generic shortcut picker.
5. Add idempotency tests: repeated preparation must reuse the same valid TEW2 container/shortcut rather than create duplicates; corrupted or partial state must fail closed and offer repair.
6. The container profile's Wine identifier must resolve to the already-installed pinned Proton 11.0-3 ARM64EC. Do not let Winlator's default profile/download logic silently substitute another Proton build or generic Wine.
7. Add CI tests for container metadata, desktop-entry target containment, fixed executable enforcement, and rejection of any shortcut whose canonical target is not the validated TEW2 installation.

This audit establishes the upstream storage/launch contract only. It does not mean the TEW2 container factory or shortcut adapter has been implemented.


## Critical Proton profile mismatch found in upstream defaults

The pinned Winlator 5.0 source declares `WineInfo.MAIN_WINE_VERSION` as Proton **11.0-7 ARM64EC**, while TEW2 pins Proton **11.0-3 ARM64EC**. Calling the container creator with the default Wine identifier would therefore select the wrong version.

The source audit also confirmed a viable path for the pinned TEW2 version: `WineInfo.fromIdentifier()` parses explicit identifiers matching `proton-<version>-<subversion>-arm64ec`, and checks `ProtonPackageManager.isInstalled()`, which looks under `ImageFs` at `opt/<identifier>`. The existing TEW2 `BionicProtonLinker` creates and verifies the symlink `imagefs_bionic/opt/proton-11.0-3-arm64ec` to the verified package in `imagefs_shared/proton`.

Required adapter behavior:
- Explicitly set the fixed container's `wineVersion` to `proton-11.0-3-arm64ec`; never rely on the Winlator default `MAIN_WINE_VERSION`.
- Before creating the container, verify that the `opt/proton-11.0-3-arm64ec` link resolves to the same canonical directory recorded by the TEW2 Proton installer, and that its profile, Wine executable and `prefixPack.txz` match the expected pinned package.
- Verify that `WineInfo.fromIdentifier(context, contentsManager, "proton-11.0-3-arm64ec")` returns a non-empty path resolving to that exact canonical directory and reports ARM64EC.
- Ensure prefix extraction and common DLL extraction use that resolved profile. Fail closed if the result points to Proton 11.0-7, another version, or an unexpected path.

This is a default-selection mismatch, not proof that Proton 11.0-3 is unusable with Winlator. The explicit identifier plus the verified `/opt` link provides the intended integration route, but the TEW2 container adapter and runtime verification are not implemented yet. Keep DXVK 2.6.1 and FEXCore 2611 pinned as well.


## Newly verified ImageFS root-path incompatibility

A direct source comparison found another integration blocker that must be resolved before constructing a Winlator container:

- In the pinned Winlator source, `ImageFs.find(Context)` always returns `new File(context.getFilesDir(), "imagefs")`.
- `ContainerManager` derives its container home from that returned root and therefore expects `filesDir/imagefs/home/xuser-<id>`.
- The current TEW2 installer instead stages the GameNative Bionic base at `filesDir/imagefs_bionic`; Proton is linked below `imagefs_bionic/opt`, and the copied game is placed below `imagefs_bionic/home/xuser/games`.
- Consequently, the current paths are internally consistent for the TEW2 staging code but are invisible to an unmodified Winlator `ImageFs.find(context)` and its `ContainerManager`.

There is also a validity distinction: upstream `ImageFs.isValid()` checks for `.winlator/.img_version`, while the TEW2 base installer currently validates its own `.tew2-bionic-imagefs-staged` marker and Bionic directories. The TEW2 marker is not a substitute for Winlator's image-version marker. Do not invent an image version or create a marker with a guessed value.

### Required resolution before container creation

1. Choose one canonical ImageFS root for both TEW2 runtime staging and the pinned Winlator engine. Do not maintain two independent copies of the Bionic root.
2. Resolve the upstream `ImageFs.find(Context)` root mapping explicitly. A filesystem alias is acceptable only after checking that `filesDir/imagefs` does not already contain a different RootFS, that the alias resolves to the exact TEW2 Bionic root, and that every Winlator component follows the alias safely.
3. Determine whether the supplied GameNative Bionic archive contains a valid Winlator `.winlator/.img_version` and compatible image metadata. If it does not, use the supported upstream image initialization/migration path or adapt the required engine classes; never write a guessed version number.
4. Verify that `ContainerManager`, `ImageFs.find(context)`, Proton lookup, prefix extraction, and the installed game all resolve beneath the same canonical root.
5. Add automated tests for root canonicalization, existing-path collision refusal, symlink target validation, and image-version metadata. Until those checks pass, do not create a container and keep JUGAR disabled.

This is a source-level compatibility finding, not a completed path migration. The current Bionic installer and Proton linker remain unchanged until the canonical-root and image-version contracts are settled.


## Follow-up: ImageFS metadata and HOME layout are also incompatible

The pinned Winlator-Ludashi 5.0 source confirms:

- Its `ImageFs.find(Context)` hardcodes `filesDir/imagefs`.
- Its `ImageFs.isValid()` requires `.winlator/.img_version`.
- Its own `ImageFsInstaller.LATEST_VERSION` is 26 and creates that marker only after its system-image installation sequence succeeds.
- The TEW2 Bionic installer currently extracts only the GameNative `imagefs_bionic.txz` base and writes `.tew2-bionic-imagefs-staged`. It does not install the engine's remaining guest components or create a verified Winlator image-version marker.
- GameNative's newer installer uses version 31 only after its complete image install sequence, including its redirect and extras guest libraries. That version cannot honestly be copied into this base-only installation.

Therefore neither 26 nor 31 may be written as a shortcut marker by TEW2. The app must not claim that the base-only image is a fully initialized Winlator ImageFS.

The HOME paths also differ:

- TEW2 currently places the game at `imagefs_bionic/home/xuser/games/TheEvilWithin2` and creates the Wine prefix at `imagefs_bionic/home/xuser/.wine`.
- Winlator's `ContainerManager` stores each container in `home/xuser-<id>` and activates one by making `home/xuser` a symlink to that container.
- A fixed Winlator container therefore expects its prefix and container-specific HOME under `home/xuser-<id>`, not an independent real `home/xuser/.wine` that the manager may replace with its active-container symlink.

### Revised integration gate

Do not create a Winlator container or launch its display activity until all of the following are resolved together:

1. One canonical root is used by the TEW2 installer and the pinned Winlator `ImageFs.find(Context)`.
2. The complete Bionic guest image has the required engine-compatible components, not just `usr/bin`, `usr/lib`, and `etc`.
3. Image-version metadata is produced by a verified compatible image-install procedure; no hand-written or guessed marker.
4. The single TEW2 container is created through Winlator's own `ContainerManager` and prefix/container-pattern workflow.
5. The game directory and prefix are placed under the container's actual HOME without being overwritten when `home/xuser` is activated as a symlink.
6. Proton 11.0-3 ARM64EC resolves to the verified TEW2 package, and the launch environment is built from that exact container.
7. A real XServer, Vulkan renderer, input path, and audio backend are started and verified before enabling JUGAR.

This supersedes any earlier suggestion that changing only the root directory or creating a marker would complete the integration. The source-level investigation is complete enough to identify the blockers; runtime integration is not yet complete.


## Fixed TEW2 container and shortcut contract (verified against pinned source)

The pinned engine's container factory and shortcut parser impose these additional constraints:

- `ContainerManager.createContainerAsync(data, contentsManager, callback)` allocates the next `home/xuser-<id>`, loads the supplied JSON, sets its Wine version, and calls `extractContainerPatternFile`. That method resolves the selected Wine profile through `WineInfo.fromIdentifier`, extracts the version-specific container pattern when present, otherwise falls back to the exact Proton package's `prefixPack.txz`, then extracts the architecture-specific common DLLs.
- The TEW2 integration must pass the exact identifier `proton-11.0-3-arm64ec`; it must verify the returned `WineInfo.path` resolves to the same canonical, hash-verified Proton package already staged for TEW2. It must not silently accept the engine's default Proton 11.0-7.
- The resulting container root is `home/xuser-<id>`. Its prefix and game files must live below that root. The engine's active `home/xuser` is only an alias to the selected container and can be replaced during activation.
- `Container.getDesktopDir()` resolves to `.wine/drive_c/users/xuser/Desktop` inside that container. The engine's `Shortcut` parser reads the desktop entry's `Name` and `Exec`, derives its executable path from the `Exec` line, and obtains the container ID from the fixed desktop-file metadata.
- The TEW2 launcher must create exactly one internal desktop entry with a fixed basename, fixed TEW2 display name, fixed working directory, and an `Exec` command targeting the validated installed `TEW2.exe`. It must validate the canonical executable path immediately before launch. No user-selected executable, shortcut import, game picker, or alternate title is permitted.
- The XServer activity's shortcut Intent must refer to that exact desktop file and the container's actual ID. The app must not construct the shortcut from an untrusted path or accept a second game shortcut.

The current TEW2 implementation still writes its prefix and game to the old real `home/xuser` path; it does not yet satisfy this contract. The next implementation step must refactor the game copy and prefix preparation to target the single container root created by Winlator, rather than attempting to adapt the old paths with a symlink alone.


## Resolution scaling option — staged, not yet active in-game

The launcher settings now expose a fixed render-scale preference (60%, 70%, 80%, 90%, 100%; default 100%) and persist it as `renderScalePercent` in `filesDir/config/game-settings.json`. This is currently a saved preference only. It does **not** yet change TEW2's internal render resolution or the XServer surface, because the Winlator renderer/display path is not integrated in this app.

Do not describe the percentage as functional or promise an FPS gain until the renderer adapter consumes this field and a real game session verifies:
- render dimensions are computed from the active output dimensions and selected percentage;
- the game image is scaled back to the display surface without stretching the aspect ratio;
- UI/text remains legible where the game renders it separately;
- changing the percentage applies at a defined safe point (preferably before launch/restart until live resize is proven);
- 100% reproduces the unscaled baseline and 80% actually reduces the internal render dimensions.

No undocumented TEW2 config variable is assumed. The PC configuration file is known, but a supported render-scale variable for this game has not been verified. Do not write speculative config keys.

## Dedicated Winlator Proton 11.0-3 archive installer

`WinlatorProtonInstaller` is separate from the existing Bionic `.wcp` installer.
It consumes the Winlator/CMOD-compatible XZ TAR asset from the verified
`GameNative/proton-wine` release `proton-11.0-3-20261221`:

- Asset: `proton-wine-11.0-3-arm64ec.wcp.xz`
- Size: `107011560` bytes
- SHA-256: `d272b48f69951fae7d7eaca02606216718ac826f7fcf298391b47aa6ee3f1cbc`
- Destination: `files/imagefs/opt/proton-11.0-3-arm64ec`

The installer requires the real Winlator ImageFS marker version 26 and Android
API 28+, downloads to a temporary file, verifies exact size and SHA-256,
extracts XZ/TAR entries with canonical-path containment checks, verifies
`bin/wine`, and swaps the staged directory into place with rollback. It does
not write ImageFS markers or create a container. It is deliberately not wired
into the Bionic runtime coordinator because that Bionic image is not the
Winlator glibc ImageFS.

## Verified ImageFS base staging — next migration layer

The pinned Winlator-Ludashi 5.0 installer does not treat the base filesystem archive alone as a complete ImageFS. Its upstream build task pins the official archive as three parts:

- Release: `https://github.com/stevenmx2/winlator-imagefs-v2/releases/download/imagefs-zstd22-opengl-928abd3/`
- Parts: `imagefs.tar.zst.00` (94,371,840 bytes), `imagefs.tar.zst.01` (94,371,840 bytes), and `imagefs.tar.zst.02` (28,807,435 bytes).
- Combined size: 217,551,115 bytes.
- SHA-256: `6d2ef38912d3818d8d6deb7ced2fcd69fcd6618012e526ee6b770f313e9c40b5`.

TEW2 now contains `WinlatorImageFsBaseInstaller`, which downloads the three pinned parts, verifies their individual sizes and combined SHA-256, extracts the Zstandard TAR into a staging directory with path/symlink containment checks, and validates the glibc base layout before atomically moving it to `files/imagefs`.

**This is only the base ImageFS layer.** It intentionally writes `.tew2-winlator-imagefs-base-staged`, not `.winlator/.img_version`. The upstream installer also installs the OpenGL fallback, Wine package assets, graphics-driver assets and supporting components before it writes version 26. Until those required steps and native libraries are migrated and verified, `WinlatorContainerPreflight` must continue to block container creation and JUGAR. The current Bionic ImageFS remains separate and is not reused as glibc.
The installer now also refuses to report an existing version-26 marker as complete unless the upstream Zink/OpenGL fallback library set and both the upstream Proton 11.0-7 base package and TEW2's fixed Proton 11.0-3 ARM64EC package are present. This is a consistency check only; it does not install missing components or create the marker.

## ImageFS staging data-preservation guard

The base ImageFS installer now refuses to replace any existing non-empty
`files/imagefs` directory unless it is the recognized base-only staging
created by this installer. This protects a pre-existing Winlator installation,
container HOME, Wine prefixes, and game data when the upstream image-version
marker is absent or incomplete. A previously staged base with its own staging
marker and the expected glibc directory layout is reused without downloading
or replacing it. This remains a base-only state: it does not enable
ContainerManager or JUGAR. An unrecognized ImageFS must be backed up or
migrated deliberately; the launcher will not erase it automatically.

## Proton 11.0-3 registration mismatch — newly verified blocker

A direct read of the pinned engine sources found that placing the TEW2 Proton archive under `imagefs/opt/proton-11.0-3-arm64ec` is not sufficient to make the container use it:

- `ProtonPackageManager.PACKAGES` registers Proton 11.0-7 ARM64EC and older packages, but does not register `proton-11.0-3-arm64ec`.
- `ProtonPackageManager.isInstalled(context, identifier)` only accepts identifiers present in that package registry and checks their corresponding `opt/<identifier>` directory.
- `WineInfo.fromIdentifier(...)` first recognizes the engine's main profile, then checks the bundled `wine_entries` and package manager. If the requested identifier is not recognized, its final fallback constructs the engine's main Wine profile.
- In this pinned revision, `WineInfo.MAIN_WINE_VERSION` and `ProtonPackageManager.DEFAULT_IDENTIFIER` both point to `proton-11.0-7-arm64ec`; the bundled resource list also includes 11.0-7, not 11.0-3.

Therefore, an unmodified `ContainerManager` can silently resolve a requested 11.0-3 identifier to the default 11.0-7 profile even when the 11.0-3 files exist. The current TEW2 WCP installer does not patch the engine registry, and the engine is not yet compiled into the TEW2 APK.

### Required fix before container creation

1. Add an explicit TEW2-only Wine profile registration/resolver for `proton-11.0-3-arm64ec`, or maintain a small documented patch to the pinned engine's `ProtonPackageManager` and `WineInfo`.
2. Verify the returned `WineInfo.identifier()` is exactly `proton-11.0-3-arm64ec`, its canonical `path` equals the hash-verified TEW2 package directory, and its `bin/wine` is executable.
3. Ensure the container's config stores that exact identifier and that prefix/container-pattern extraction uses the same package.
4. Add a regression test proving that a missing or unknown identifier fails closed instead of silently falling back to 11.0-7.

Until this resolver is integrated and tested, do not create the TEW2 container and keep JUGAR disabled. This is a verified source-level mismatch, not a claim that Proton 11.0-3 itself is incompatible.

## TEW2 fixed Proton profile resolver

Added `WinlatorProtonProfile` as a fail-closed resolver for the TEW2 runtime. It does not ask Winlator's `WineInfo.fromIdentifier()` to resolve an arbitrary string and does not accept its default profile. It checks the one literal identifier `proton-11.0-3-arm64ec`, canonical containment under `imagefs/opt`, canonical containment of `bin/wine` under that package, and executable permission. `WinlatorContainerPreflight` now calls this resolver before any container work.

This closes the app-side ambiguity at preflight, but it is not yet the engine integration: the pinned upstream `ProtonPackageManager` registry and `WineInfo` default remain 11.0-7, and the Winlator engine is not yet compiled into the TEW2 APK. The eventual ContainerManager adapter must pass the verified package path/profile explicitly and verify the resulting container config and shortcut use the same identifier. Until that adapter exists, container creation and JUGAR remain blocked.

## Pinned engine patch for TEW2 Proton resolution

A source patch is now stored at `patches/winlator-tew2-proton-11.0-3.patch`. It adds a dedicated `WineInfo.fromIdentifier()` branch for the exact TEW2 identifier. The branch resolves only `imagefs/opt/proton-11.0-3-arm64ec`, checks canonical path containment and executable `bin/wine`, and returns an empty path for a missing/invalid package. It deliberately does not fall through to the engine's default Proton 11.0-7.

The patch is a migration artifact for the pinned upstream submodule; it is not automatically applied to the current APK, because the Winlator engine is not yet compiled into the TEW2 app. Before engine integration, CI must verify that the patch applies cleanly to the pinned commit. When integration begins, the build must apply this patch to the checked-out engine source and add a runtime assertion that the created container's `wineVersion` and resolved `WineInfo.identifier()` both equal `proton-11.0-3-arm64ec`.


## Upstream 5.1 review — migration remains pinned to 5.0 for now

A release review on 2026-12-29 found Winlator-Ludashi 5.1 (tag `5.1`, release commit `99a1bc0`, published 2026-12-25). Its release notes describe a rewritten native X++ backend, DisplayX as the default renderer, and updates to Freedreno, PulseAudio 17/Oboe and ALSA.

The 5.1 Gradle application module and Android manifest still retain the same broad app-integration shape: it remains an Android application with Winlator's own Application class, activities, services, resources and native CMake project. It is not a drop-in Android library for this launcher. Its CMake project also retains the large X server/renderer/native dependency graph.

Decision:
- Keep the TEW2 submodule pinned to the already-audited 5.0 commit until the 5.1 Java/Kotlin API, native ABI, ImageFS assets, and launch lifecycle have been diffed and tested as a coherent migration.
- Do not move the submodule pointer to 5.1 solely because it is newer. That would invalidate the existing source-level audit and Proton resolver patch assumptions without delivering a working TEW2 launch path.
- When the migration begins, inventory the smallest coherent backend. The 5.1 X++/DisplayX path may be evaluated as a renderer option, but it must include its JNI/native sources, Android lifecycle, guest environment and audio initialization; do not cherry-pick the activity or renderer class alone.
- Keep the existing TEW2-only container and fixed-executable constraints. No generic Winlator home screen, storefront, game picker or user-defined shortcuts are to be exposed.

This is a source/configuration review only. No 5.1 engine code has been merged into TEW2, no runtime was replaced, and no gameplay capability is claimed.


## Exact upstream ImageFS completion sequence — audited directly

A direct read of the pinned 5.0 `ImageFsInstaller` confirms the version-26 marker is written only after this ordered sequence succeeds:

1. Clear the previous system-image contents while deliberately preserving the user's `home` directory and selected installed Wine package directories under `opt`.
2. Extract the full bundled `imagefs.tar.zst` into the canonical ImageFS root.
3. Install the Zink/OpenGL fallback through `OpenGLDriverManager.ensureZinkFallback(context, imageFs.getLibDir())`.
4. Extract every Wine archive named by the engine's `R.array.wine_entries` resource into `opt/<identifier>`.
5. Extract bundled graphics-driver assets listed by `R.array.wrapper_graphics_driver_version_entries` through `AdrenotoolsManager`.
6. Run the optional Goldberg component installer (not a prerequisite for TEW2 game identity, but part of upstream's normal installation routine).
7. Create the ImageFS version marker using `ImageFs.createImgVersionFile(LATEST_VERSION)`, where the pinned version is 26.
8. Create the SDL2 compatibility symlink and reset stored container image-version metadata.

The source has both interactive and silent entry points; both use the same core ordering and create the marker only after full image extraction, OpenGL fallback, Wine archives, and driver assets report success. The base-only TEW2 staging installer does not implement these upstream asset/resource managers and must not write the marker.

### Consequences for the next migration commit

- The existing TEW2 three-part Zstandard archive is the full root filesystem archive, but extracting it alone is not equivalent to the upstream silent installer.
- The current TEW2 Proton 11.0-3 installer is a separate profile installation. It does not replace the upstream Wine resource set and does not register itself in `ProtonPackageManager`.
- The engine's default Proton 11.0-7 package is installed from its own `wine_entries` assets. Keep the TEW2 11.0-3 package as an additional fixed profile and apply the dedicated resolver patch; do not relabel 11.0-7 as 11.0-3.
- Zink fallback and driver installation depend on upstream Java classes, resources, asset payloads and native support. Copying only their manager classes without their resource arrays and assets cannot complete installation.
- Before implementing the migration, inventory the exact `wine_entries` and graphics-driver resource arrays plus the referenced asset files at the pinned commit. Then port the smallest complete installer dependency set and test every required file before writing version 26.
- Preserve `home` and existing user data. Do not call upstream's destructive root-clearing routine on an unrecognized existing ImageFS; the TEW2 migration must retain its current fail-closed backup/data-preservation policy.

This section is a source audit of the upstream installer sequence. It does not add that installer to the TEW2 APK, install any ImageFS component, or enable ContainerManager/JUGAR.


## Pinned 5.0 resource and asset inventory

The pinned upstream `arrays.xml` defines exactly one bundled Wine entry: `proton-11.0-7-arm64ec`. Its wrapper graphics-driver array contains `System` and `turnip27.0.0`. The TEW2 integration must preserve that upstream baseline and install the fixed Proton 11.0-3 profile as an additional, separately verified profile.

Relevant tracked upstream assets at the pinned commit include:

- `graphics_driver/opengl_zink.tzst` (17,499,538 bytes): bundled Zink/OpenGL payload consumed by `OpenGLDriverManager.ensureZinkFallback()`.
- `graphics_driver/adrenotools-turnip27.0.0.tzst` (2,638,783 bytes): bundled Turnip driver consumed by `AdrenotoolsManager`.
- `graphics_driver/wrapper.tzst` (679,087 bytes), `graphics_driver/extra_libs.tzst` (5,182,372 bytes), and `graphics_driver/gladio/` (license files, `libGL.so.1`, and source metadata).
- `alsa.tzst` (733,182 bytes), `pulseaudio.tzst` (1,453,965 bytes), `input_dlls.tzst` (514,355 bytes), `layers.tzst` (4,447,187 bytes), and `container_pattern_common.tzst` (40,450,609 bytes).
- Wine component payloads under `wincomponents/`, including Direct3D, DirectSound, DirectShow, XAudio, and VC runtime archives.
- `fexcore/fexcore-2611.tzst` (1,326,084 bytes), `box64/box64-0.4.5.tzst` (3,557,029 bytes), and `wowbox64/wowbox64-0.4.2.tzst` (1,015,193 bytes).

The full `imagefs.tar.zst` is not tracked in the source tree: upstream's Gradle `downloadImageFS` task downloads its three parts, verifies the total size and SHA-256, then stages it under `app/src/main/assets`. The Proton 11.0-7 archive is likewise fetched by the upstream Gradle `downloadProton` task to match `wine_entries`.

### Important upstream manifest discrepancy

The pinned upstream Gradle `downloadProton` task declares `proton-11.0-7-arm64ec.tar.zst` as 108,427,229 bytes with SHA-256 `c66a0cc66f9010576d9453c502d2e8e0d80c7d35766a9e6e46ed1baccbd59bb3`. The separate `ProtonPackageManager` registry declares the same identifier/archive family as 108,435,031 bytes with SHA-256 `c73d8280ddcae2818e7c8a8af5799ae32ec1d694e0ba11fb4f474c0121cda44a`. These are conflicting manifests and must not be mixed. The TEW2 migration should use the Gradle asset's exact verified bytes if reproducing the upstream `wine_entries` installation path, or keep the separately pinned Proton 11.0-3 package on its own independent size/hash contract. Do not silently substitute one manifest for the other.

The tracked asset inventory and manifests were read from the pinned upstream commit. This is an audit only; the TEW2 APK still does not include the upstream asset manager/resource set, and no ImageFS version marker or playable container is enabled by this documentation change.

## Progress checkpoint — Actions #202 and component inventory

- Actions run #202 (commit `f82317e40925770eaab7cccc3cd308e3b88ec66f`) completed successfully. The TEW2 app compiles with the Winlator glibc base installer invoked after the pinned Bionic runtime package stage.
- The base installer only downloads, verifies, safely extracts and stages the pinned ImageFS archive. It intentionally does not write `.winlator/.img_version`, create a container, or claim a complete Winlator installation.
- The 14 ARM64 helper shared libraries are packaged in the APK under `jniLibs/arm64-v8a`; this is not equivalent to installing the guest Wine/driver components or compiling the Winlator engine.
- The pinned upstream `arrays.xml` declares only `proton-11.0-7-arm64ec` as its built-in Wine entry. TEW2 must therefore add and resolve its own explicit `proton-11.0-3-arm64ec` profile in the contents/profile layer; simply copying the upstream array or accepting its default would violate the TEW2 runtime pin.
- The upstream ImageFS completion sequence installs Wine entries, graphics-driver entries and fallback components before creating version 26 metadata. The base-only TEW2 stage is not allowed to create that marker.

### Next implementation gate

Before attempting a container adapter, inventory and port the smallest complete contents/profile/imagefs installation path that:
1. Registers the pinned TEW2 Proton 11.0-3 ARM64EC profile without silently selecting 11.0-7.
2. Installs/validates required guest utilities and graphics fallback components from the pinned upstream manifests.
3. Preserves the existing ImageFS and HOME on interruption, with staging/rollback.
4. Produces version metadata only through a fully validated installation sequence.
5. Exposes a narrow TEW2-only API; no generic container or game picker is brought into the app.

Until this gate is met, `WinlatorContainerPreflight` must continue to fail closed and `JUGAR` must remain disabled.


## Current TEW2 integration status — 2026-12-29

The earlier source-audit checkpoints and their “next implementation gate” are
historical. The current branch has since added the following source-level
integration:

1. A non-destructive ImageFS completion installer. It verifies the staged
   base marker and Proton 11.0-3 profile, installs the pinned Zink fallback,
   available Adrenotools drivers and the declared Wine resource entry, creates
   the SDL2 link, re-verifies Proton, and writes version 26 only after success.
   It does not call the upstream root-clearing installer.
2. A fixed Proton-backed TEW2 container factory using the upstream
   ContentsManager and ContainerManager. It rejects duplicate or mismatched
   TEW2 containers and relies on the audited WineInfo resolver for the exact
   11.0-3 ARM64EC identifier.
3. A TEW2-only game-copy flow that validates the selected game before and
   after copying, writes transactionally into the active container HOME, and
   creates a fixed desktop shortcut.
4. A TEW2 touch-control profile cloned from the pinned PC Gamepad template.
   It keeps the left W/A/S/D stick and action buttons, removes the right
   mouse-movement stick, and is validated from the desktop shortcut.
5. A guarded XServerDisplayActivity launch bridge. The TEW2 launch Intent
   enables an engine-owned direct camera-touch surface below the control
   overlay. Camera drags send relative WinHandler mouse movement and taps send
   clicks, with sensitivity read from the launcher setting.

These are code integrations, not device-test results. JUGAR remains disabled
until ImageFS initialization, container creation, game copy, XServer startup,
renderer/audio behavior, controls and actual TEW2 gameplay are verified on
the target Android device. The APK build must also pass for the latest commit
before it is offered as a test build.
