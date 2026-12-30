package app.tew2.android;

import android.content.Context;

import com.winlator.cmod.R;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.contents.AdrenotoolsManager;
import com.winlator.cmod.contents.OpenGLDriverManager;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.xenvironment.ImageFs;

import java.io.File;

/**
 * Completes only the missing, non-destructive Winlator ImageFS initialization
 * steps over the already verified TEW2 base stage. It never clears ImageFS,
 * HOME, or the pinned Proton 11.0-3 profile.
 */
public final class WinlatorImageFsCompletionInstaller {
    public interface Callback {
        void onProgress(String message);
        void onComplete(Result result);
    }

    public static final class Result {
        public final boolean complete;
        public final String message;
        public final File imageRoot;
        private Result(boolean complete, String message, File imageRoot) {
            this.complete = complete;
            this.message = message;
            this.imageRoot = imageRoot;
        }
    }

    private WinlatorImageFsCompletionInstaller() {}

    public static void complete(Context context, Callback callback) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            File root = null;
            try {
                root = new File(app.getFilesDir(), "imagefs").getCanonicalFile();
                File baseMarker = new File(root, ".tew2-winlator-imagefs-base-staged");
                if (!isRecognizedBaseStage(baseMarker)) {
                    throw new Exception("La base ImageFS no coincide con el archivo Winlator-Ludashi 5.0 verificado.");
                }
                WinlatorProtonProfile.Result proton = WinlatorProtonProfile.inspect(root);
                if (!proton.valid) throw new Exception(proton.message);

                ImageFs imageFs = ImageFs.find(root);
                File versionFile = imageFs.getImgVersionFile();
                File canonicalVersionFile = versionFile.getCanonicalFile();
                if (!canonicalVersionFile.toPath().startsWith(root.toPath())
                        || java.nio.file.Files.isSymbolicLink(versionFile.toPath())) {
                    throw new Exception("La ruta del marcador ImageFS no es segura.");
                }
                if (versionFile.isFile()) {
                    String marker = readFirstLine(versionFile).trim();
                    if (!"26".equals(marker)) {
                        throw new Exception("Existe un marcador ImageFS distinto de 26; no se sobrescribirá.");
                    }
                }

                progress(callback, "Instalando el fallback OpenGL/Zink oficial sin borrar ImageFS…");
                OpenGLDriverManager.ensureZinkFallback(app, imageFs.getLibDir());

                progress(callback, "Instalando los controladores Winlator incluidos en el APK…");
                AdrenotoolsManager drivers = new AdrenotoolsManager(app);
                String[] driverEntries = app.getResources().getStringArray(
                        R.array.wrapper_graphics_driver_version_entries);
                for (String driver : driverEntries) {
                    if (driver == null || driver.trim().isEmpty()
                            || "System".equalsIgnoreCase(driver)) continue;
                    if (drivers.isFromResources(driver) && !drivers.extractDriverFromResources(driver)) {
                        throw new Exception("No se pudo instalar el controlador incluido: " + driver);
                    }
                }

                progress(callback, "Instalando el runtime Wine base requerido por Winlator…");
                String[] wineEntries = app.getResources().getStringArray(R.array.wine_entries);
                File opt = new File(root, "opt").getCanonicalFile();
                if (!opt.toPath().startsWith(root.toPath()) || opt.equals(root)) {
                    throw new Exception("La carpeta imagefs/opt sale de la raíz privada de ImageFS.");
                }
                if (!opt.isDirectory() && !opt.mkdirs()) {
                    throw new Exception("No se pudo preparar imagefs/opt.");
                }
                for (String version : wineEntries) {
                    if (version == null || !version.matches("[A-Za-z0-9._-]+")) {
                        throw new Exception("Identificador Wine no válido en los recursos.");
                    }
                    // Never replace the separately downloaded, hash-verified TEW2 Proton.
                    if (WinlatorProtonProfile.IDENTIFIER.equals(version)) continue;
                    File target = new File(opt, version).getCanonicalFile();
                    if (!target.toPath().startsWith(opt.toPath()) || target.equals(opt)) {
                        throw new Exception("La ruta del runtime Wine sale de imagefs/opt.");
                    }
                    File wine = new File(target, "bin/wine");
                    if (wine.isFile()) continue;

                    File staging = new File(opt, "." + version + ".tew2-staging");
                    File backup = new File(opt, "." + version + ".tew2-backup");
                    FileUtils.delete(staging);
                    FileUtils.delete(backup);
                    if (!staging.mkdirs()) throw new Exception("No se pudo crear staging para " + version);
                    boolean extracted = TarCompressorUtils.extract(
                            TarCompressorUtils.Type.ZSTD, app, version + ".tar.zst", staging);
                    if (!extracted || !new File(staging, "bin/wine").isFile()) {
                        FileUtils.delete(staging);
                        throw new Exception("No se pudo instalar el runtime Wine requerido: " + version);
                    }
                    if (target.exists() && !target.renameTo(backup)) {
                        FileUtils.delete(staging);
                        throw new Exception("No se pudo respaldar el runtime anterior: " + version);
                    }
                    if (!staging.renameTo(target)) {
                        if (backup.exists()) backup.renameTo(target);
                        FileUtils.delete(staging);
                        throw new Exception("No se pudo activar el runtime Wine: " + version);
                    }
                    FileUtils.delete(backup);
                }

                File sdlLink = new File(imageFs.getLibDir(), "libSDL2-2.0.so.0");
                if (!sdlLink.exists()) {
                    FileUtils.symlink("libSDL2-2.0.so", sdlLink.getAbsolutePath());
                }
                if (!sdlLink.exists()) throw new Exception("No se pudo crear el enlace SDL2 requerido.");

                // Verify Proton again after every operation that writes under ImageFS.
                proton = WinlatorProtonProfile.inspect(root);
                if (!proton.valid) throw new Exception("El perfil Proton TEW2 cambió durante la inicialización: "
                        + proton.message);

                progress(callback, "Verificando ImageFS y escribiendo el marcador oficial 26…");
                if (!versionFile.isFile()) imageFs.createImgVersionFile(26);
                if (!versionFile.isFile() || imageFs.getVersion() != 26) {
                    throw new Exception("No se pudo verificar el marcador oficial ImageFS 26.");
                }

                ContainerManager manager = new ContainerManager(app);
                for (Container container : manager.getContainers()) {
                    container.putExtra("imgVersion", null);
                    container.saveData();
                }

                finish(callback, new Result(true,
                        "ImageFS Winlator-Ludashi 5.0 completado sin borrar HOME ni Proton 11.0-3 ARM64EC.",
                        root));
            } catch (Exception error) {
                finish(callback, new Result(false,
                        "No se pudo completar ImageFS de forma segura: "
                                + error.getClass().getSimpleName() + ": "
                                + String.valueOf(error.getMessage()), root));
            }
        }, "TEW2-Winlator-ImageFs-Completion").start();
    }

    private static boolean isRecognizedBaseStage(File marker) {
        if (!marker.isFile() || java.nio.file.Files.isSymbolicLink(marker.toPath())) return false;
        try (java.io.BufferedReader reader =
                     new java.io.BufferedReader(new java.io.FileReader(marker))) {
            return "source=Winlator-Ludashi 5.0".equals(reader.readLine())
                    && "archive_sha256=6d2ef38912d3818d8d6deb7ced2fcd69fcd6618012e526ee6b770f313e9c40b5".equals(reader.readLine())
                    && reader.readLine() == null;
        } catch (Exception invalid) {
            return false;
        }
    }

    private static String readFirstLine(File file) throws Exception {
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(file))) {
            String line = reader.readLine();
            return line == null ? "" : line;
        }
    }

    private static void progress(Callback callback, String message) {
        if (callback != null) callback.onProgress(message);
    }

    private static void finish(Callback callback, Result result) {
        if (callback != null) callback.onComplete(result);
    }
}
