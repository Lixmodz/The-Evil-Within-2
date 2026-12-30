package app.tew2.android;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import com.winlator.cmod.contents.AdrenotoolsManager;
import com.winlator.cmod.core.GPUInformation;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Creates and validates the one permitted Winlator desktop shortcut.
 *
 * The target is deliberately fixed to the TEW2 installation below the active
 * Winlator HOME. This class does not create containers or start XServer.
 */
public final class WinlatorTew2Shortcut {
    public static final String FILE_NAME = "The Evil Within 2.desktop";
    private static final String RELATIVE_GAME_PATH = "games/TheEvilWithin2";
    // Use forward slashes because Winlator's Shortcut parser applies StringUtils.unescape()
    // to Exec; raw Windows backslashes are treated as escape prefixes and corrupt the Z: path.
    // XServerDisplayActivity normalizes this path when building the winhandler command.
    private static final String EXEC_PATH = "Z:/home/xuser/games/TheEvilWithin2/TEW2.exe";

    public static final class Result {
        public final boolean valid;
        public final String message;
        public final File desktopFile;
        public final File executable;

        private Result(boolean valid, String message, File desktopFile, File executable) {
            this.valid = valid;
            this.message = message;
            this.desktopFile = desktopFile;
            this.executable = executable;
        }
    }

    private WinlatorTew2Shortcut() {}

    public static Result create(Context context, File imageRoot, int containerId, File gameDirectory) {
        if (imageRoot == null || containerId < 1 || gameDirectory == null) {
            return fail("Faltan datos del contenedor TEW2.");
        }
        try {
            File home = new File(imageRoot, "home").getCanonicalFile();
            File containerRoot = new File(home, "xuser-" + containerId).getCanonicalFile();
            if (!containerRoot.toPath().startsWith(home.toPath()) || !containerRoot.isDirectory()) {
                return fail("El directorio del contenedor sale de HOME o no existe.");
            }
            File activeHome = new File(home, "xuser");
            if (!java.nio.file.Files.isSymbolicLink(activeHome.toPath())
                    || !activeHome.getCanonicalFile().equals(containerRoot)) {
                return fail("El alias HOME activo no apunta al contenedor TEW2 seleccionado.");
            }
            File expectedGame = new File(containerRoot, RELATIVE_GAME_PATH).getCanonicalFile();
            File suppliedGame = gameDirectory.getCanonicalFile();
            if (!suppliedGame.equals(expectedGame) || !suppliedGame.isDirectory()) {
                return fail("La carpeta del juego no coincide con HOME/games/TheEvilWithin2.");
            }
            GameIdentityValidator.Result identity = GameIdentityValidator.validate(suppliedGame);
            if (!identity.valid) return fail("Juego rechazado: " + identity.message);

            File executable = new File(suppliedGame, "TEW2.exe").getCanonicalFile();
            if (!executable.toPath().startsWith(suppliedGame.toPath()) || !executable.isFile()) {
                return fail("TEW2.exe no está dentro de la carpeta validada.");
            }
            File desktop = new File(containerRoot,
                    ".wine/drive_c/users/xuser/Desktop").getCanonicalFile();
            File desktopExpected = new File(containerRoot,
                    ".wine/drive_c/users/xuser/Desktop").getAbsoluteFile();
            if (!desktop.toPath().startsWith(containerRoot.toPath())
                    || !desktopExpected.mkdirs() && !desktopExpected.isDirectory()
                    || !desktopExpected.getCanonicalFile().toPath().startsWith(containerRoot.toPath())) {
                return fail("No se pudo resolver el escritorio del contenedor.");
            }
            File shortcut = new File(desktop, FILE_NAME);
            File temporary = new File(desktop, FILE_NAME + ".tmp");
            if (temporary.exists() && !temporary.delete()) {
                return fail("No se pudo limpiar el archivo temporal del acceso directo.");
            }
            int controlsProfileId = Tew2ControlsProfileInstaller.ensureProfile(context);
            SharedPreferences settings = context.getSharedPreferences("tew2_settings", Context.MODE_PRIVATE);
            String resolution = settings.getString("resolution", "720p");
            String screenSize = "1280x720";
            if ("540p".equals(resolution)) screenSize = "960x540";
            else if ("900p".equals(resolution)) screenSize = "1600x900";
            else if ("1080p".equals(resolution)) screenSize = "1920x1080";
            boolean vsync = "Activado".equals(settings.getString("vsync", "Desactivado"));
            String driverVersion = settings.getString("vulkanDriver", "turnip27.0.0");
            String vulkanApiVersion = resolveVulkanApiVersion(context, driverVersion);
            String graphicsDriverId = "System".equalsIgnoreCase(driverVersion) ? "" : driverVersion;
            String graphicsConfig = "vulkanVersion=" + vulkanApiVersion + ";version=" + graphicsDriverId
                    + ";blacklistedExtensions=;maxDeviceMemory=0;presentMode=mailbox;syncFrame=0"
                    + ";disablePresentWait=0;resourceType=auto;bcnEmulation=auto"
                    + ";bcnEmulationType=compute;bcnEmulationCache=0;gpuName=Device";
            String data = "[Desktop Entry]\n"
                    + "Type=Application\n"
                    + "Name=The Evil Within 2\n"
                    + "Exec=wine \"" + EXEC_PATH + "\"\n"
                    + "Path=" + EXEC_PATH.substring(0, EXEC_PATH.lastIndexOf('/')) + "\n"
                    + "Terminal=false\n"
                    + "StartupNotify=true\n"
                    + "\n[Extra Data]\n"
                    + "container_id=" + containerId + "\n"
                    + "controlsProfile=" + controlsProfileId + "\n"
                    + "hideCursor=1\n"
                    + "screenSize=" + screenSize + "\n"
                    + "graphicsDriver=wrapper\n"
                    + "graphicsDriverConfig=" + graphicsConfig + "\n"
                    + "rendererPresentMode=fifo\n";
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(data.getBytes(StandardCharsets.UTF_8));
                output.getFD().sync();
            }
            if (shortcut.exists() && !shortcut.delete()) {
                temporary.delete();
                return fail("No se pudo reemplazar el acceso directo TEW2 anterior.");
            }
            if (!temporary.renameTo(shortcut)) {
                temporary.delete();
                return fail("No se pudo guardar el acceso directo TEW2.");
            }
            return inspect(imageRoot, containerId, suppliedGame, shortcut);
        } catch (Exception error) {
            return fail("No se pudo crear el acceso directo fijo: " + error.getMessage());
        }
    }

    private static String resolveVulkanApiVersion(Context context, String driverId) throws Exception {
        String actualVersion;
        if (driverId == null || driverId.trim().isEmpty()) {
            throw new Exception("No hay un driver Vulkan seleccionado.");
        }
        if ("System".equalsIgnoreCase(driverId)) {
            actualVersion = GPUInformation.getStartupVulkanVersion("System", context, null);
        } else {
            AdrenotoolsManager manager = new AdrenotoolsManager(context);
            String library = manager.ensureDriverLibrary(driverId);
            File driverDirectory = new File(manager.getDriverPath(driverId));
            File libraryFile = new File(driverDirectory, library);
            if (library.isEmpty() || !driverDirectory.isDirectory()
                    || !new File(driverDirectory, "meta.json").isFile() || !libraryFile.isFile()) {
                throw new Exception("El driver seleccionado no está instalado o está incompleto: " + driverId);
            }
            actualVersion = GPUInformation.getStartupVulkanVersion(driverId, context, libraryFile);
        }
        if (actualVersion == null || !actualVersion.matches("[0-9]+\\.[0-9]+\\.[0-9]+")) {
            throw new Exception("No se pudo verificar la versión Vulkan real del driver " + driverId
                    + " (detectada: " + actualVersion + ").");
        }
        String[] parts = actualVersion.split("\\.");
        return parts[0] + "." + parts[1];
    }

    public static Result inspect(File imageRoot, int containerId, File gameDirectory, File shortcut) {
        try {
            if (imageRoot == null || containerId < 1 || gameDirectory == null || shortcut == null) {
                return fail("Faltan datos para validar el acceso directo.");
            }
            File home = new File(imageRoot, "home").getCanonicalFile();
            File containerRoot = new File(home, "xuser-" + containerId).getCanonicalFile();
            File activeHome = new File(home, "xuser");
            if (!containerRoot.toPath().startsWith(home.toPath()) || !containerRoot.isDirectory()
                    || !java.nio.file.Files.isSymbolicLink(activeHome.toPath())
                    || !activeHome.getCanonicalFile().equals(containerRoot)) {
                return fail("El contenedor no es el HOME activo válido.");
            }
            File expectedGame = new File(containerRoot, RELATIVE_GAME_PATH).getCanonicalFile();
            File suppliedGame = gameDirectory.getCanonicalFile();
            File expectedShortcut = new File(containerRoot,
                    ".wine/drive_c/users/xuser/Desktop/" + FILE_NAME).getCanonicalFile();
            File actualShortcut = shortcut.getCanonicalFile();
            if (!expectedGame.equals(suppliedGame) || !actualShortcut.equals(expectedShortcut)
                    || !actualShortcut.isFile()) {
                return fail("El acceso directo no pertenece al contenedor o al juego TEW2 fijo.");
            }
            GameIdentityValidator.Result identity = GameIdentityValidator.validate(suppliedGame);
            if (!identity.valid) return fail("Juego rechazado: " + identity.message);
            File executable = new File(suppliedGame, "TEW2.exe").getCanonicalFile();
            if (!executable.isFile() || !executable.toPath().startsWith(suppliedGame.toPath())) {
                return fail("El ejecutable TEW2 no es válido.");
            }
            String text = new String(java.nio.file.Files.readAllBytes(actualShortcut.toPath()),
                    StandardCharsets.UTF_8);
            String expectedExec = "Exec=wine \"" + EXEC_PATH + "\"";
            String expectedId = "[Extra Data]\ncontainer_id=" + containerId;
            if (!text.contains(expectedExec) || !text.contains(expectedId)
                    || !text.contains("hideCursor=1")
                    || !hasValidControlsProfile(imageRoot, text)
                    || text.contains("wfm.exe") || text.contains("steam://")
                    || text.contains("http://") || text.contains("https://")) {
                return fail("El acceso directo fue modificado o no apunta al TEW2 fijo.");
            }
            return new Result(true, "Acceso directo fijo de The Evil Within 2 verificado.",
                    actualShortcut, executable);
        } catch (Exception error) {
            return fail("No se pudo validar el acceso directo: " + error.getMessage());
        }
    }

    private static boolean hasValidControlsProfile(File imageRoot, String desktopText) {
        try {
            int id = 0;
            for (String line : desktopText.split("\\r?\\n")) {
                if (line.startsWith("controlsProfile=")) {
                    id = Integer.parseInt(line.substring("controlsProfile=".length()).trim());
                    break;
                }
            }
            if (id < 1 || imageRoot.getParentFile() == null) return false;
            File profiles = new File(imageRoot.getParentFile(), "profiles").getCanonicalFile();
            File profile = new File(profiles, "controls-" + id + ".icp").getCanonicalFile();
            if (!profile.toPath().startsWith(profiles.toPath()) || !profile.isFile()
                    || java.nio.file.Files.isSymbolicLink(profile.toPath())) return false;
            JSONObject json = new JSONObject(new String(
                    java.nio.file.Files.readAllBytes(profile.toPath()), StandardCharsets.UTF_8));
            if (!"The Evil Within 2".equals(json.optString("name"))) return false;
            JSONArray elements = json.optJSONArray("elements");
            if (elements == null) return false;
            boolean leftStick = false;
            for (int i = 0; i < elements.length(); i++) {
                JSONObject element = elements.optJSONObject(i);
                if (element == null) continue;
                String type = element.optString("type", "");
                JSONArray bindings = element.optJSONArray("bindings");
                boolean mouseMove = false;
                boolean movement = false;
                if (bindings != null) for (int j = 0; j < bindings.length(); j++) {
                    String binding = bindings.optString(j, "");
                    if (binding.startsWith("MOUSE_MOVE_")) mouseMove = true;
                    if ("KEY_W".equals(binding) || "KEY_A".equals(binding)
                            || "KEY_S".equals(binding) || "KEY_D".equals(binding)) movement = true;
                }
                if (("STICK".equals(type) || "DYNAMIC_STICK".equals(type)) && mouseMove) return false;
                if (("STICK".equals(type) || "DYNAMIC_STICK".equals(type)) && movement) leftStick = true;
            }
            return leftStick;
        } catch (Exception invalid) {
            return false;
        }
    }

    private static Result fail(String message) {
        return new Result(false, message, null, null);
    }
}
