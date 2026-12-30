package app.tew2.android;

import android.app.Activity;
import android.content.Intent;

import com.winlator.cmod.XServerDisplayActivity;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;

import java.io.File;

/** Validates the one TEW2 shortcut and opens Winlator's real XServer activity. */
public final class WinlatorTew2Launcher {
    public static final class Result {
        public final boolean started;
        public final String message;
        private Result(boolean started, String message) {
            this.started = started;
            this.message = message;
        }
    }

    private WinlatorTew2Launcher() {}

    public static Result launch(Activity activity, File gameDirectory) {
        try {
            if (activity == null || gameDirectory == null) {
                return fail("Falta la carpeta instalada de The Evil Within 2.");
            }
            File imageRoot = new File(activity.getFilesDir(), "imagefs").getCanonicalFile();
            File home = new File(imageRoot, "home").getCanonicalFile();
            File game = gameDirectory.getCanonicalFile();
            File games = game.getParentFile();
            File containerRoot = games == null ? null : games.getParentFile();
            if (containerRoot == null || !containerRoot.getName().startsWith("xuser-")) {
                return fail("La carpeta no pertenece al HOME de un contenedor Winlator.");
            }
            int containerId;
            try {
                containerId = Integer.parseInt(containerRoot.getName().substring("xuser-".length()));
            } catch (NumberFormatException invalidId) {
                return fail("El ID del contenedor TEW2 no es válido.");
            }
            File expectedContainer = new File(home, "xuser-" + containerId).getCanonicalFile();
            File expectedGame = new File(expectedContainer, "games/TheEvilWithin2").getCanonicalFile();
            if (containerId < 1 || !expectedContainer.toPath().startsWith(home.toPath())
                    || !containerRoot.getCanonicalFile().equals(expectedContainer)
                    || !game.equals(expectedGame)) {
                return fail("La carpeta instalada no coincide con la ruta TEW2 fija.");
            }

            WinlatorContainerPreflight.Result preflight = WinlatorContainerPreflight.inspect(activity);
            if (!preflight.ready) return fail(preflight.message);

            WinlatorProtonProfile.Result proton = WinlatorProtonProfile.inspect(imageRoot);
            if (!proton.valid) return fail(proton.message);

            ContainerManager manager = new ContainerManager(activity);
            Container container = manager.getContainerById(containerId);
            if (container == null || !"The Evil Within 2".equals(container.getName())
                    || !WinlatorProtonProfile.IDENTIFIER.equals(container.getWineVersion())) {
                return fail("El ID no corresponde al contenedor TEW2 con Proton 11.0-7 ARM64EC.");
            }

            // Apply the selected AdrenoTools Vulkan package to the real Winlator container.
            String selectedDriver = activity.getSharedPreferences("tew2_settings", Activity.MODE_PRIVATE)
                    .getString("vulkanDriver", "turnip27.0.0");
            com.winlator.cmod.contents.AdrenotoolsManager driverManager =
                    new com.winlator.cmod.contents.AdrenotoolsManager(activity);
            if (selectedDriver == null || selectedDriver.isEmpty()
                    || "System".equalsIgnoreCase(selectedDriver)
                    || "Driver del sistema".equalsIgnoreCase(selectedDriver)) {
                container.setRendererDriverId("system");
            } else {
                String library = driverManager.ensureDriverLibrary(selectedDriver);
                if (library.isEmpty()) {
                    return fail("El driver Vulkan seleccionado no está instalado o no contiene una biblioteca válida: "
                            + selectedDriver);
                }
                container.setRendererDriverId(selectedDriver);
            }
            boolean showFps = activity.getSharedPreferences("tew2_settings", Activity.MODE_PRIVATE)
                    .getBoolean("show_fps", false);
            container.setShowFPS(showFps);
            container.saveData();

            File shortcutFile = new File(expectedContainer,
                    ".wine/drive_c/users/xuser/Desktop/" + WinlatorTew2Shortcut.FILE_NAME);
            // Regenerate the fixed shortcut from the current launcher settings before launch.
            WinlatorTew2Shortcut.Result shortcut = WinlatorTew2Shortcut.create(
                    activity, imageRoot, containerId, game);
            if (!shortcut.valid) return fail(shortcut.message);

            Intent intent = new Intent(activity, XServerDisplayActivity.class);
            intent.putExtra("container_id", containerId);
            intent.putExtra("shortcut_path", shortcut.desktopFile.getAbsolutePath());
            intent.putExtra("shortcut_name", "The Evil Within 2");
            intent.putExtra("tew2_camera_touch", true);
            intent.putExtra("tew2_disable_sidebar", true);
            activity.startActivity(intent);
            return new Result(true, "XServer de Winlator recibió el contenedor TEW2 y su acceso directo fijo.");
        } catch (Exception error) {
            return fail("No se pudo iniciar XServer para TEW2: "
                    + error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage()));
        }
    }

    private static Result fail(String message) {
        return new Result(false, message);
    }
}
