package app.tew2.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.AdrenotoolsManager;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.fexcore.FEXCorePreset;
import com.winlator.cmod.core.Callback;
import com.winlator.cmod.core.WineInfo;
import com.winlator.cmod.core.GPUInformation;

import org.json.JSONObject;

import java.io.File;

/**
 * Creates and activates the one fixed Winlator container used by TEW2.
 * The container is built from the pinned Proton prefixPack.txz through the
 * upstream ContainerManager; no hand-written Wine prefix is fabricated.
 */
public final class WinlatorTew2ContainerFactory {
    public interface ResultCallback {
        void onComplete(Result result);
    }

    public static final class Result {
        public final boolean ready;
        public final String message;
        public final int containerId;
        public final File containerRoot;
        public final File activeHome;

        private Result(boolean ready, String message, int containerId,
                       File containerRoot, File activeHome) {
            this.ready = ready;
            this.message = message;
            this.containerId = containerId;
            this.containerRoot = containerRoot;
            this.activeHome = activeHome;
        }
    }

    private static final String CONTAINER_NAME = "The Evil Within 2";
    private static final String SCREEN_SIZE = "1280x720";
    private static final String FEXCORE_VERSION = "2611";
    private static final String DXVK_VERSION = "2.6-2-gplasync";

    private static String performanceDxvkConfig() {
        return "version=" + DXVK_VERSION
                + ",framerate=0,async=1,asyncCache=1"
                + ",vkd3dVersion=None,vkd3dLevel=12_1"
                + ",ddrawrapper=none,csmt=3,gpuName=NVIDIA GeForce GTX 480"
                + ",videoMemorySize=2048,strict_shader_math=1"
                + ",OffscreenRenderingMode=fbo,renderer=gl";
    }

    private static String buildGraphicsDriverConfig(Context context, String driverId) throws Exception {
        if (driverId == null || driverId.trim().isEmpty()) {
            throw new Exception("No hay un driver Vulkan seleccionado.");
        }
        String actualVersion;
        String configDriverId = driverId;
        if ("System".equalsIgnoreCase(driverId)) {
            configDriverId = "";
            actualVersion = GPUInformation.getStartupVulkanVersion("System", context, null);
        } else {
            AdrenotoolsManager manager = new AdrenotoolsManager(context);
            String library = manager.ensureDriverLibrary(driverId);
            File driverDir = new File(manager.getDriverPath(driverId));
            File libraryFile = new File(driverDir, library);
            if (library.isEmpty() || !driverDir.isDirectory()
                    || !new File(driverDir, "meta.json").isFile() || !libraryFile.isFile()) {
                throw new Exception("El paquete AdrenoTools seleccionado no está instalado o está incompleto: " + driverId);
            }
            actualVersion = GPUInformation.getStartupVulkanVersion(driverId, context, libraryFile);
            if (actualVersion == null || "Unknown".equalsIgnoreCase(actualVersion)) {
                actualVersion = readDeclaredVulkanVersion(new File(driverDir, "meta.json"));
            }
        }
        if (actualVersion == null || !actualVersion.matches("[0-9]+\\.[0-9]+\\.[0-9]+")) {
            throw new Exception("No se pudo verificar la versión Vulkan real del driver " + driverId
                    + " (detectada: " + actualVersion + ").");
        }
        String[] parts = actualVersion.split("\\.");
        String apiVersion = parts[0] + "." + parts[1];
        return "vulkanVersion=" + apiVersion + ";version=" + configDriverId
                + ";blacklistedExtensions=;maxDeviceMemory=0;presentMode=mailbox;syncFrame=0"
                + ";disablePresentWait=0;resourceType=auto;bcnEmulation=auto"
                + ";bcnEmulationType=compute;bcnEmulationCache=0;gpuName=Device";
    }

    private static String readDeclaredVulkanVersion(File metaFile) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(metaFile)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > 65536) return null;
                out.write(buffer, 0, count);
            }
            JSONObject meta = new JSONObject(new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
            String value = meta.optString("driverVersion", "").replace("Vulkan", "").trim();
            return value.matches("[0-9]+.[0-9]+.[0-9]+") ? value : null;
        } catch (Exception ignored) { return null; }
    }

    private static void applyPinnedPerformanceProfile(Container container) throws Exception {
        if (container == null) throw new Exception("Container TEW2 no disponible.");
        container.setEmulator(Container.DEFAULT_EMULATOR);
        container.setFEXCoreVersion(FEXCORE_VERSION);
        container.setFEXCorePreset(FEXCorePreset.PERFORMANCE);
        container.setDXWrapper(Container.DEFAULT_DXWRAPPER);
        container.setDXWrapperConfig(performanceDxvkConfig());
        container.saveData();
    }

    private WinlatorTew2ContainerFactory() {}

    public static void createOrActivate(Context context, ResultCallback callback) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                File imageRoot = new File(app.getFilesDir(), "imagefs").getCanonicalFile();
                WinlatorProtonProfile.Result proton = WinlatorProtonProfile.inspect(imageRoot);
                if (!proton.valid) throw new Exception(proton.message);

                String identifier = WinlatorProtonProfile.IDENTIFIER;
                File expectedWine = new File(proton.packageDirectory, "bin/wine").getCanonicalFile();
                if (!expectedWine.isFile() || !expectedWine.canExecute()
                        || !new File(proton.packageDirectory, "prefixPack.txz").isFile()) {
                    throw new Exception("El perfil Proton no contiene los archivos que ContainerManager necesita.");
                }

                // Mirror Winlator-Ludashi: resolve the user's selected AdrenoTools
                // package, probe its actual Vulkan API version, and pin the same ID
                // into both the container renderer and wrapper configuration.
                SharedPreferences settings = app.getSharedPreferences("tew2_settings", Context.MODE_PRIVATE);
                String selectedDriver = settings.getString("vulkanDriver", "turnip27.0.0");
                String graphicsDriverConfig = buildGraphicsDriverConfig(app, selectedDriver);

                ContentsManager contents = new ContentsManager(app);
                // WineInfo resolves non-default Proton packages through the
                // ContentsManager profile index. A fresh manager has no index
                // until syncContents() is called; without this, the fixed
                // Proton package can be misidentified as an empty Wine path.
                contents.syncContents();
                ContentProfile dxvkProfile = contents.getProfileByEntryName("dxvk-" + DXVK_VERSION);
                if (dxvkProfile == null || dxvkProfile.remoteUrl != null
                        || dxvkProfile.type != ContentProfile.ContentType.CONTENT_TYPE_DXVK) {
                    throw new Exception("DXVK " + DXVK_VERSION
                            + " no está instalado en el gestor de contenidos Winlator; no se creará un contenedor con una versión distinta.");
                }
                WineInfo wineInfo = WineInfo.fromIdentifier(app, contents, identifier);
                if (wineInfo.path == null || wineInfo.path.isEmpty()
                        || !new File(wineInfo.path).getCanonicalFile().equals(proton.packageDirectory)) {
                    throw new Exception("Winlator no reconoce Proton 11.0-7 ARM64EC como runtime instalado.");
                }

                ContainerManager manager = new ContainerManager(app);
                Container existing = null;
                for (Container candidate : manager.getContainers()) {
                    if (!CONTAINER_NAME.equals(candidate.getName())) continue;
                    if (!identifier.equals(candidate.getWineVersion())) {
                        throw new Exception("Ya existe un contenedor TEW2 con un perfil Wine distinto; no se creará otro ni se cambiará su runtime.");
                    }
                    if (existing != null) {
                        throw new Exception("Hay más de un contenedor TEW2; se requiere resolver el duplicado antes de continuar.");
                    }
                    existing = candidate;
                }

                if (existing != null) {
                    applyPinnedPerformanceProfile(existing);
                    existing.setRendererDriverId(selectedDriver);
                    existing.setGraphicsDriver(Container.DEFAULT_GRAPHICS_DRIVER);
                    existing.setGraphicsDriverConfig(graphicsDriverConfig);
                    existing.saveData();
                    manager.activateContainer(existing);
                    deliver(callback, success(imageRoot, existing));
                    return;
                }

                JSONObject data = new JSONObject();
                data.put("name", CONTAINER_NAME);
                data.put("screenSize", SCREEN_SIZE);
                data.put("wineVersion", identifier);
                data.put("envVars", Container.DEFAULT_ENV_VARS);
                data.put("graphicsDriver", Container.DEFAULT_GRAPHICS_DRIVER);
                data.put("graphicsDriverConfig", graphicsDriverConfig);
                data.put("rendererDriverId", selectedDriver);
                data.put("dxwrapper", Container.DEFAULT_DXWRAPPER);
                data.put("dxwrapperConfig", performanceDxvkConfig());
                data.put("fexcoreVersion", FEXCORE_VERSION);
                data.put("fexcorePreset", FEXCorePreset.PERFORMANCE);
                data.put("audioDriver", Container.DEFAULT_AUDIO_DRIVER);
                data.put("wincomponents", Container.DEFAULT_WINCOMPONENTS);
                data.put("drives", Container.DEFAULT_DRIVES);
                data.put("emulator", Container.DEFAULT_EMULATOR);
                data.put("startupSelection", Container.STARTUP_SELECTION_ESSENTIAL);
                data.put("showFPS", false);

                // Upstream createContainerAsync constructs a default Handler(), so
                // invoke it on the main thread (not from this worker thread).
                new Handler(Looper.getMainLooper()).post(() ->
                        manager.createContainerAsync(data, contents, new Callback<Container>() {
                            @Override
                            public void call(Container created) {
                                if (created == null) {
                                    deliver(callback, failure("ContainerManager no pudo extraer prefixPack.txz para crear el contenedor TEW2."));
                                    return;
                                }
                                try {
                                    applyPinnedPerformanceProfile(created);
                                    created.setRendererDriverId(selectedDriver);
                                    created.setGraphicsDriver(Container.DEFAULT_GRAPHICS_DRIVER);
                                    created.setGraphicsDriverConfig(graphicsDriverConfig);
                                    created.saveData();
                                    manager.activateContainer(created);
                                    deliver(callback, success(imageRoot, created));
                                } catch (Exception error) {
                                    deliver(callback, failure("No se pudo activar el HOME del contenedor TEW2: "
                                            + String.valueOf(error.getMessage())));
                                }
                            }
                        }));
            } catch (Exception error) {
                deliver(callback, failure("No se pudo preparar el contenedor TEW2: "
                        + error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage())));
            }
        }, "TEW2-Winlator-ContainerFactory").start();
    }

    private static Result success(File imageRoot, Container container) {
        File home = new File(imageRoot, "home");
        File root = new File(home, "xuser-" + container.id);
        return new Result(true,
                "Contenedor TEW2 creado y activado con Proton 11.0-7 ARM64EC.",
                container.id, root, new File(home, "xuser"));
    }

    private static Result failure(String message) {
        return new Result(false, message, 0, null, null);
    }

    private static void deliver(ResultCallback callback, Result result) {
        if (callback == null) return;
        new Handler(Looper.getMainLooper()).post(() -> callback.onComplete(result));
    }
}
