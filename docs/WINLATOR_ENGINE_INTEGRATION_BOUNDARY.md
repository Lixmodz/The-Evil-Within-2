# Winlator-Ludashi engine integration boundary

Pinned upstream:
- Repository: StevenMXZ/Winlator-Ludashi
- Revision: ed625d37439038d26e2edd43e2fee7b9c0b98004

TEW2 application:
- Module: :app
- Namespace/application ID: app.tew2.android
- Existing application entry point: .MainActivity
- Existing native build: app/src/main/cpp/CMakeLists.txt (TEW2 Vulkan helper only)

## Verified Java contract

At the pinned revision:
- com.winlator.cmod.WinlatorApplication extends android.app.Application and its onCreate() initializes UiStrings, ExternalController and Winlator logging.
- com.winlator.cmod.XServerDisplayActivity extends AppCompatActivity.
- ContainerManager(Context) is public.
- ContentsManager(Context) is public.
- ContainerManager.createContainerAsync(JSONObject, ContentsManager, Callback<Container>) is public and returns void.
- ContainerManager.activateContainer(Container) is public and returns void.
- ContainerManager.getContainerById(int) is public and returns Container.
- Callback<T> is com.winlator.cmod.core.Callback<T>.

These APIs are not available to TEW2 merely because the upstream Git submodule exists. Their compiled classes and runtime dependencies must be packaged in the TEW2 APK.

## Integration constraints

1. Keep TEW2's launcher activity and its exclusive The Evil Within 2 (2017) folder validation. Do not expose Winlator's generic launcher as the app entry point.
2. WinlatorApplication is final and performs required initialization. Manifest application-class integration must be explicit; a wrapper cannot subclass it. Any alternative delegation must preserve its initialization behavior and be tested.
3. Upstream currently builds as an Android application module, not an Android library. Its Gradle configuration uses AGP 8.8.0, Kotlin Android 2.0.21 and Kotlin Compose plugin 2.0.21. TEW2 currently uses AGP 8.7.3 and does not apply those Kotlin plugins.
4. The upstream manifest contributes XServerDisplayActivity, services, receivers, metadata, permissions, themes and resources. Only the XServer/runtime subset should be merged, while keeping TEW2's launcher and application identity.
5. Upstream CMake builds multiple targets and native dependencies, including winlator, vulkan_renderer, fakeinput, OpenXR, AdrenoTools, WFG/LSFG and ZeroFG. TEW2's current CMake builds only tew2vulkan. Copying only selected JNI .so files or renaming expected libraries does not constitute a native integration.
6. ImageFS initialization must use a non-destructive, version-correct path. Do not call upstream ImageFsInstaller.installFromAssets() unchanged after TEW2 has staged Proton/game data because that installer clears its root directory.
7. Proton must resolve explicitly to proton-11.0-3-arm64ec; never silently use Winlator's default 11.0-7.
8. The XServer launch must use the validated container ID and TEW2 shortcut path. Do not rely on XServer's generic wfm.exe fallback.

## Required integration sequence

- Reconcile Gradle plugins, dependencies, namespaces and resource collisions.
- Define the minimal upstream manifest contribution and application initialization.
- Integrate upstream Java/Kotlin sources and resources as a coherent runtime, not isolated classes.
- Port the upstream native build targets and all pinned dependencies into the TEW2 ABI build; verify the actual packaged libraries.
- Adapt ImageFS initialization without destructive reinstallation and verify the real marker/layout.
- Create and activate the fixed TEW2 container using ContainerManager and ContentsManager, explicitly binding Proton 11.0-3.
- Create/validate the TEW2 shortcut and launch XServerDisplayActivity with its required extras.
- Connect renderer, audio, touch input and resolution scaling, then run device-level tests.

## Launch gate

The current preflight is intentionally read-only. A successful Gradle build or reflection check is not proof that the engine can launch a Windows process. Keep JUGAR disabled until the integrated APK contains the actual Java classes, required native libraries, initialized application, valid ImageFS, Proton profile, active container, shortcut and XServer path. Gameplay, video, audio and input require device testing and must not be reported as working before that testing.


## Additional manifest and application verification

The pinned upstream manifest confirms:
- Its application class is `com.winlator.cmod.WinlatorApplication`.
- It declares its own exported launcher activity `com.winlator.cmod.MainActivity`; this activity must not become TEW2's launcher.
- `com.winlator.cmod.XServerDisplayActivity` is declared separately, uses the upstream fullscreen theme, launches in `singleTask`, and is exported by upstream.
- The manifest also declares multiple services, receivers, providers, metadata entries, permissions, and resources. Importing the whole manifest would expand TEW2's app surface and can introduce unresolved providers/resources or conflicting app identity.
- `WinlatorApplication.onCreate()` calls `UiStrings.install(this)`, `ExternalController.initializeBlockedDevices(this)`, and `WinlatorLogcatLogger.syncAppSession(this)`. These are required upstream startup side effects, not optional cosmetic setup.
- The TEW2 manifest currently has no custom Application class and declares only its own `.MainActivity`; the upstream Application bytecode and its complete dependencies are not yet part of the TEW2 APK.

## Build strategy decision

Do not add the upstream `:app` as a project dependency: it is an Android application module with its own application ID/namespace, launcher activity, manifest, resources and native build. Do not switch TEW2's application plugin or manifest to upstream values.

The safe integration unit is a deliberately extracted Android library module (for example `:winlator-engine`) built from the pinned upstream source revision. That extraction must:
- apply compatible Android library, Kotlin Android and Compose plugins without changing TEW2's application identity;
- include the upstream Java/Kotlin packages, resources, assets and required dependencies as a coherent set;
- retain `WinlatorApplication` initialization through a TEW2-owned Application implementation that delegates the verified initialization behavior, or another tested integration that preserves it (the upstream class is final);
- merge only the runtime components needed for XServer and its services/providers, excluding the upstream generic launcher and unrelated storefront/VR surfaces;
- build and package the actual upstream native targets and their dependencies for the target ABI.

This extraction is not yet implemented. The current APK build still validates the TEW2 launcher and its preflight contracts; it does not prove that Winlator's Java/Kotlin engine or XServer is packaged.

## Latest CI verification

The documentation/boundary commit passed Android CI:
- Workflow run: 218
- Run ID: 52655464972
- Result: success
- Steps included pinned runtime asset inventory, pinned engine source checks, integration-boundary checks and debug APK build.

A green CI result here means the current TEW2 app builds and its boundary checks pass. It is not an engine-launch or gameplay test.


## Implemented extraction stage (TEW2 commits after the boundary audit)

A first, deliberately limited Android library extraction is now present:
- Gradle module: `:winlator-engine`, plugin `com.android.library`.
- The module compiles the pinned submodule's complete Java/Kotlin source tree and includes its resource and asset directories.
- Its manifest is intentionally minimal; the upstream generic launcher manifest is not merged.
- TEW2's `:app` now depends on `:winlator-engine`.
- TEW2's minimum SDK was aligned to API 28, matching the upstream engine's declared minimum.
- `Tew2WinlatorApplication` is the TEW2-owned active Application class. It reproduces the pinned upstream startup hooks: `UiStrings.install`, `ExternalController.initializeBlockedDevices`, and `WinlatorLogcatLogger.syncAppSession`, plus locale-cache invalidation. This avoids subclassing the upstream final `WinlatorApplication`.
- `WinlatorContainerPreflight` now verifies the upstream Application class is present and that the TEW2-owned adapter is the active Application.

This is a Java/Kotlin + resources/assets extraction stage only. The upstream CMake targets and their transitive native dependencies are not yet built into the APK; the XServer manifest component is not yet merged; no engine container has been created or activated. The native-library, ImageFS, Proton, container, shortcut and XServer launch gates therefore remain closed. The debug APK build must complete successfully before even this source-extraction stage is considered build-verified.


## Native build audit — pinned upstream revision

The upstream native build has now been inspected at the pinned revision, including its root CMake file and key subdirectories.

Confirmed build requirements:
- Upstream declares CMake minimum 3.22.1 and its Android Gradle build pins NDK `29.0.14206865`.
- The upstream root CMake declares the runtime libraries `winlator`, `fakeinput`, `vulkan_renderer`, and `VkLayer_vulkan_pacer`.
- The Vulkan renderer pulls in WFG and LSFG/DXBC translation, ZeroFG host code, AdrenoTools and shader compilation.
- The separate `ludashix11` target reuses Vulkan renderer sources and links Android, Vulkan, EGL/GLES, AdrenoTools, WFG and ZeroFG.
- The root CMake unconditionally adds OpenXR, patchelf, AdrenoTools, WFG, LSFG import, Ludashi X11 and the Rust `ludashisteam` client. The Rust client requires Cargo and the Android NDK linker. It is not safe to enable this root CMake in TEW2 as-is without either supplying the Rust toolchain and every transitive dependency or maintaining a reviewed TEW2-specific native build graph.
- The only declared Git submodule in upstream `.gitmodules` is `app/src/main/cpp/adrenotools`, sourced from `Pipetto-crypto/libadrenotools`. The upstream root CMake directly adds this directory, so recursive submodule checkout is required.

Toolchain correction:
- TEW2's Android workflow previously installed NDK `27.2.12479018`.
- Upstream `app/build.gradle` explicitly pins NDK `29.0.14206865`.
- TEW2 now installs and pins NDK `29.0.14206865` for its own Android native build, and the engine contract script checks both declarations.
- This corrects the toolchain mismatch; it does not mean upstream native targets have been integrated.

Native integration remains gated. The current TEW2 CMake is still the app's own helper build; do not claim that it emits the upstream Winlator libraries. The next implementation must build the minimal coherent XServer/Vulkan dependency graph, determine whether Steam Rust support is actually required for this fixed offline TEW2 launch path, and verify the resulting packaged ARM64 libraries before opening the launch gate.


## First native CMake integration attempt

The pinned upstream Java source contains a static loader for `ludashix11` in `NativeX11View`, so the alternate X11 library is retained in the first native build rather than excluded speculatively. The main XServer path also contains optional Steam Java integration, but TEW2's fixed direct Proton shortcut does not use the upstream Steam Rust protocol client.

A guarded build switch was added to the pinned upstream CMake source:
- `TEW2_BUILD_STEAM_RUST` defaults to OFF for TEW2.
- When OFF, CMake skips `ludashi-steam-client`, the Rust Cargo build dependency on `winlator`, and the optional `steam_optional` shared library.
- All other upstream targets remain in the native graph for this first build, including `winlator`, `fakeinput`, `vulkan_renderer`, `VkLayer_vulkan_pacer`, `ludashix11`, OpenXR, AdrenoTools, WFG, LSFG and ZeroFG.

The `:winlator-engine` Android Library now declares upstream CMake as its external native build, pins NDK 29.0.14206865, and restricts the first native build to arm64-v8a. This is the first actual attempt to compile upstream native targets into the TEW2 APK. CI must now establish whether the complete transitive graph builds successfully; a successful build alone still does not prove device launch.
