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
