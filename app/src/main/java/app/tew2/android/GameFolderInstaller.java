package app.tew2.android;

import android.content.Context;
import android.net.Uri;
import android.os.StatFs;

import androidx.documentfile.provider.DocumentFile;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Installs only the validated TEW2 folder into the fixed Proton-backed
 * Winlator container. The copy is transactional and never targets a guessed HOME.
 */
public final class GameFolderInstaller {
    private static final long EXTRA_SPACE = 512L * 1024L * 1024L;
    private static final int MAX_FILES = 150000;
    private static final int MAX_DEPTH = 32;

    public interface Callback {
        void onProgress(String message);
        void onComplete(boolean ready, String message, File gameDirectory);
    }

    private static final class Entry {
        final DocumentFile source;
        final String relative;
        final boolean directory;
        final long size;
        Entry(DocumentFile source, String relative, boolean directory, long size) {
            this.source = source;
            this.relative = relative;
            this.directory = directory;
            this.size = size;
        }
    }

    private GameFolderInstaller() {}

    /** Returns the already installed TEW2 directory without copying it again. */
    public static File findInstalled(Context context) {
        try {
            File imageRoot = new File(context.getFilesDir(), "imagefs").getCanonicalFile();
            File home = new File(imageRoot, "home").getCanonicalFile();
            com.winlator.cmod.container.ContainerManager manager =
                    new com.winlator.cmod.container.ContainerManager(context);
            com.winlator.cmod.container.Container match = null;
            for (com.winlator.cmod.container.Container candidate : manager.getContainers()) {
                if (!"The Evil Within 2".equals(candidate.getName())) continue;
                if (!WinlatorProtonProfile.IDENTIFIER.equals(candidate.getWineVersion())) return null;
                if (match != null) return null;
                match = candidate;
            }
            if (match == null || match.id < 1) return null;
            File containerRoot = new File(home, "xuser-" + match.id).getCanonicalFile();
            if (!containerRoot.isDirectory() || !containerRoot.toPath().startsWith(home.toPath())) return null;
            File game = new File(containerRoot, "games/TheEvilWithin2").getCanonicalFile();
            if (!game.toPath().startsWith(containerRoot.toPath()) || !game.isDirectory()) return null;
            GameIdentityValidator.Result identity = GameIdentityValidator.validate(game);
            if (!identity.valid) return null;
            File executable = new File(game, "TEW2.exe").getCanonicalFile();
            if (!executable.isFile() || !executable.toPath().startsWith(game.toPath())) return null;
            File shortcut = new File(containerRoot,
                    ".wine/drive_c/users/xuser/Desktop/" + WinlatorTew2Shortcut.FILE_NAME);
            WinlatorTew2Shortcut.Result checked = WinlatorTew2Shortcut.inspect(
                    context, imageRoot, match.id, game, shortcut);
            return checked.valid ? game : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    public static void install(Context context, Uri treeUri, Callback callback) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                DocumentFile root = DocumentFile.fromTreeUri(app, treeUri);
                if (root == null || !root.isDirectory()) {
                    throw new Exception("No se puede abrir la carpeta seleccionada.");
                }
                GameIdentityValidator.Result identity = GameIdentityValidator.validate(root);
                if (!identity.valid) {
                    throw new Exception("Juego rechazado. Esta app solo permite The Evil Within 2 (2017): "
                            + identity.message);
                }
                progress(callback, "Validando Proton 11.0-7 y creando el contenedor fijo TEW2…");
                WinlatorTew2ContainerFactory.createOrActivate(app, container -> {
                    if (!container.ready) {
                        callbackDone(callback, false, container.message, null);
                        return;
                    }
                    WinlatorContainerPreflight.Result preflight =
                            WinlatorContainerPreflight.inspect(app);
                    if (!preflight.ready) {
                        callbackDone(callback, false,
                                "El contenedor se creó, pero la comprobación final falló:\n"
                                        + preflight.message, null);
                        return;
                    }
                    new Thread(() -> {
                        try {
                            copyIntoContainer(app, root, container, callback);
                        } catch (Exception error) {
                            callbackDone(callback, false,
                                    "No se pudo instalar The Evil Within 2: "
                                            + error.getClass().getSimpleName() + ": "
                                            + String.valueOf(error.getMessage()), null);
                        }
                    }, "TEW2-Game-Copy").start();
                });
            } catch (Exception error) {
                callbackDone(callback, false, "No se pudo preparar la carpeta del juego: "
                        + error.getClass().getSimpleName() + ": "
                        + String.valueOf(error.getMessage()), null);
            }
        }, "TEW2-GameFolderInstaller").start();
    }

    private static void copyIntoContainer(Context context, DocumentFile sourceRoot,
                                          WinlatorTew2ContainerFactory.Result container,
                                          Callback callback) throws Exception {
        File imageRoot = new File(context.getFilesDir(), "imagefs").getCanonicalFile();
        File home = new File(imageRoot, "home").getCanonicalFile();
        File expectedContainer = new File(home, "xuser-" + container.containerId).getCanonicalFile();
        if (container.containerId < 1 || !expectedContainer.isDirectory()
                || !expectedContainer.toPath().startsWith(home.toPath())
                || expectedContainer.equals(home)
                || container.containerRoot == null
                || !container.containerRoot.getCanonicalFile().equals(expectedContainer)) {
            throw new Exception("ContainerManager devolvió un HOME que no coincide con el ID TEW2.");
        }
        File activeHome = new File(home, "xuser");
        if (!java.nio.file.Files.isSymbolicLink(activeHome.toPath())
                || !activeHome.getCanonicalFile().equals(expectedContainer)) {
            throw new Exception("El alias home/xuser no apunta al contenedor TEW2 activo.");
        }

        List<Entry> entries = new ArrayList<>();
        long totalBytes = collect(sourceRoot, "", 0, entries);
        if (entries.isEmpty()) throw new Exception("La carpeta del juego está vacía.");
        File parent = new File(expectedContainer, "games").getCanonicalFile();
        if (!parent.toPath().startsWith(expectedContainer.toPath())) {
            throw new Exception("La ruta games sale del HOME TEW2.");
        }
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new Exception("No se pudo crear la carpeta games del contenedor.");
        }
        StatFs stat = new StatFs(parent.getAbsolutePath());
        long available = stat.getAvailableBytes();
        if (totalBytes > Long.MAX_VALUE - EXTRA_SPACE || available < totalBytes + EXTRA_SPACE) {
            throw new Exception("Espacio insuficiente en el almacenamiento privado del contenedor. "
                    + "Se requieren " + formatBytes(totalBytes + EXTRA_SPACE)
                    + " y hay " + formatBytes(available) + " disponibles.");
        }

        File destination = new File(parent, "TheEvilWithin2");
        File staging = new File(parent, ".TheEvilWithin2.staging");
        File backup = new File(parent, ".TheEvilWithin2.backup");
        assertChild(parent, destination);
        assertChild(parent, staging);
        assertChild(parent, backup);
        deleteTree(staging);
        deleteTree(backup);
        if (!staging.mkdirs()) throw new Exception("No se pudo crear la carpeta temporal de instalación.");

        long copied = 0;
        try {
            for (Entry entry : entries) {
                File output = new File(staging, entry.relative).getCanonicalFile();
                assertChild(staging, output);
                if (entry.directory) {
                    if (!output.isDirectory() && !output.mkdirs()) {
                        throw new Exception("No se pudo crear " + entry.relative);
                    }
                    continue;
                }
                File outputParent = output.getParentFile();
                if (outputParent == null || (!outputParent.isDirectory() && !outputParent.mkdirs())) {
                    throw new Exception("No se pudo crear la ruta de " + entry.relative);
                }
                try (InputStream input = new BufferedInputStream(
                             context.getContentResolver().openInputStream(entry.source.getUri()));
                     FileOutputStream raw = new FileOutputStream(output);
                     BufferedOutputStream out = new BufferedOutputStream(raw)) {
                    if (input == null) throw new Exception("No se pudo leer " + entry.relative);
                    byte[] buffer = new byte[1024 * 1024];
                    int count;
                    long fileBytes = 0;
                    while ((count = input.read(buffer)) != -1) {
                        out.write(buffer, 0, count);
                        fileBytes += count;
                        copied += count;
                        if (callback != null) {
                            progress(callback, "Copiando TEW2: " + formatBytes(copied)
                                    + " / " + formatBytes(totalBytes));
                        }
                    }
                    out.flush();
                    raw.getFD().sync();
                    if (entry.size > 0 && fileBytes != entry.size) {
                        throw new Exception("El tamaño copiado no coincide: " + entry.relative);
                    }
                }
            }

            GameIdentityValidator.Result stagedIdentity = GameIdentityValidator.validate(staging);
            if (!stagedIdentity.valid) {
                throw new Exception("La copia no conserva la identidad de The Evil Within 2: "
                        + stagedIdentity.message);
            }

            if (destination.exists() && !destination.renameTo(backup)) {
                throw new Exception("No se pudo respaldar la instalación TEW2 anterior.");
            }
            if (!staging.renameTo(destination)) {
                if (backup.exists()) backup.renameTo(destination);
                throw new Exception("No se pudo activar la carpeta final del juego.");
            }

            WinlatorTew2Shortcut.Result shortcut = WinlatorTew2Shortcut.create(
                    context, imageRoot, container.containerId, destination);
            if (!shortcut.valid) {
                deleteTree(destination);
                if (backup.exists()) backup.renameTo(destination);
                throw new Exception("La copia terminó, pero el acceso directo fijo no pasó la validación: "
                        + shortcut.message);
            }
            deleteTree(backup);
            callbackDone(callback, true,
                    "The Evil Within 2 (2017) copiado y validado en el contenedor Proton 11.0-7. "
                            + shortcut.message
                            + " La preparación estática terminó; JUGAR puede iniciar la primera prueba real de XServer, Wine, Vulkan, audio y controles.",
                    destination);
        } catch (Exception error) {
            deleteTree(staging);
            if (backup.exists() && !destination.exists()) backup.renameTo(destination);
            throw error;
        }
    }

    private static long collect(DocumentFile dir, String relative, int depth,
                                List<Entry> entries) throws Exception {
        if (depth > MAX_DEPTH) throw new Exception("La estructura de carpetas es demasiado profunda.");
        long total = 0;
        for (DocumentFile child : dir.listFiles()) {
            String name = child.getName();
            if (name == null || name.isEmpty() || name.equals(".") || name.equals("..")
                    || name.contains("/") || name.contains("\\\\")) {
                throw new Exception("Nombre de archivo no válido dentro de la carpeta del juego.");
            }
            String path = relative.isEmpty() ? name : relative + "/" + name;
            if (child.isDirectory()) {
                entries.add(new Entry(child, path, true, 0));
                long nested = collect(child, path, depth + 1, entries);
                if (total > Long.MAX_VALUE - nested) throw new Exception("Tamaño total fuera de rango.");
                total += nested;
            } else if (child.isFile()) {
                long size = child.length();
                entries.add(new Entry(child, path, false, size));
                if (size > 0) {
                    if (total > Long.MAX_VALUE - size) throw new Exception("Tamaño total fuera de rango.");
                    total += size;
                }
            }
            if (entries.size() > MAX_FILES) throw new Exception("La carpeta contiene demasiados elementos.");
        }
        return total;
    }

    private static void assertChild(File parent, File child) throws Exception {
        File canonicalParent = parent.getCanonicalFile();
        File canonicalChild = child.getCanonicalFile();
        if (!canonicalChild.toPath().startsWith(canonicalParent.toPath())
                || canonicalChild.equals(canonicalParent)) {
            throw new Exception("Ruta de instalación fuera del directorio permitido.");
        }
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        try {
            if (java.nio.file.Files.isSymbolicLink(file.toPath())) {
                java.nio.file.Files.deleteIfExists(file.toPath());
                return;
            }
        } catch (Exception ignored) { return; }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteTree(child);
        }
        file.delete();
    }

    private static void progress(Callback callback, String message) {
        if (callback != null) callback.onProgress(message);
    }

    private static void callbackDone(Callback callback, boolean ready, String message, File directory) {
        if (callback != null) callback.onComplete(ready, message, directory);
    }

    private static String formatBytes(long bytes) {
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(java.util.Locale.US, "%.2f GB", bytes / (1024d * 1024d * 1024d));
        }
        return String.format(java.util.Locale.US, "%.0f MB", bytes / (1024d * 1024d));
    }
}
