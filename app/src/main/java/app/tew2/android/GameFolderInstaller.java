package app.tew2.android;

import android.content.Context;
import android.net.Uri;
import android.os.StatFs;

import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Copies the user-selected SAF game folder into Bionic HOME so Wine can
 * address it through a normal filesystem path. The original folder is untouched.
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

    public static void install(Context context, Uri treeUri, Callback callback) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            File destination = null;
            try {
                DocumentFile root = DocumentFile.fromTreeUri(app, treeUri);
                if (root == null || !root.isDirectory()) throw new Exception("No se puede abrir la carpeta seleccionada.");
                GameIdentityValidator.Result identity = GameIdentityValidator.validate(root);
                if (!identity.valid) {
                    throw new Exception("Juego rechazado. Esta app solo permite The Evil Within 2 (2017): " + identity.message);
                }
                WinlatorContainerPreflight.Result container = WinlatorContainerPreflight.inspect(app);
                if (!container.ready) {
                    throw new Exception("Contenedor Winlator no listo: " + container.message
                            + " La copia del juego queda detenida para no instalarlo en HOME incorrecto.");
                }
                // Container migration is intentionally fail-closed until the real
                // ContainerManager factory and fixed TEW2 shortcut are wired.
                throw new Exception("ImageFS y HOME activo detectados, pero falta conectar la creación "
                        + "del contenedor TEW2 con ContainerManager y su perfil Proton 11.0-3 ARM64EC. "
                        + "No se copiará el juego a una ruta provisional.");
                File image = new File(imageRoot, "home/xuser");
                File games = new File(image, "games");
                if (!games.isDirectory() && !games.mkdirs() && !games.isDirectory()) {
                    throw new Exception("No se pudo crear HOME/games dentro de Bionic.");
                }
                destination = new File(games, "TheEvilWithin2");
                File marker = new File(destination, ".tew2-game-copy-ready");
                if (marker.isFile() && GameIdentityValidator.validate(destination).valid) {
                    callbackDone(callback, true, "La copia local verificada de The Evil Within 2 (2017) ya está preparada.", destination);
                    return;
                }

                List<Entry> entries = new ArrayList<>();
                long totalBytes = collect(root, "", 0, entries);
                if (entries.size() > MAX_FILES) throw new Exception("La carpeta contiene demasiados elementos.");
                StatFs stat = new StatFs(app.getFilesDir().getAbsolutePath());
                long required = totalBytes > Long.MAX_VALUE - EXTRA_SPACE ? Long.MAX_VALUE : totalBytes + EXTRA_SPACE;
                if (stat.getAvailableBytes() < required) {
                    throw new Exception("Espacio insuficiente. Se necesitan aproximadamente "
                            + formatBytes(required) + " libres para copiar el juego sin modificar el original.");
                }

                File staging = new File(games, "TheEvilWithin2.installing");
                deleteTree(staging);
                if (!staging.mkdirs() && !staging.isDirectory()) throw new Exception("No se pudo crear la carpeta temporal del juego.");
                long copied = 0;
                byte[] buffer = new byte[1024 * 1024];
                for (Entry entry : entries) {
                    File out = new File(staging, entry.relative);
                    if (entry.directory) {
                        if (!out.isDirectory() && !out.mkdirs() && !out.isDirectory()) throw new Exception("No se pudo crear: " + entry.relative);
                        continue;
                    }
                    File parent = out.getParentFile();
                    if (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) throw new Exception("No se pudo crear la carpeta de: " + entry.relative);
                    try (InputStream in = app.getContentResolver().openInputStream(entry.source.getUri());
                         FileOutputStream stream = new FileOutputStream(out)) {
                        if (in == null) throw new Exception("El proveedor no permitió leer: " + entry.relative);
                        int n;
                        while ((n = in.read(buffer)) != -1) {
                            stream.write(buffer, 0, n);
                            copied += n;
                            if ((copied & 0x0FFFFFFFL) < n) {
                                StatFs currentSpace = new StatFs(app.getFilesDir().getAbsolutePath());
                                if (currentSpace.getAvailableBytes() < EXTRA_SPACE) {
                                    throw new Exception("Se agotó el margen de almacenamiento durante la copia; el original permanece intacto.");
                                }
                            }
                            if (callback != null) callback.onProgress("Copiando juego… " + formatBytes(copied) + " / " + formatBytes(totalBytes));
                        }
                        stream.getFD().sync();
                    }
                    if (entry.size >= 0 && out.length() != entry.size) throw new Exception("La copia quedó incompleta: " + entry.relative);
                }

                GameIdentityValidator.Result copiedIdentity = GameIdentityValidator.validate(staging);
                if (!copiedIdentity.valid) {
                    deleteTree(staging);
                    throw new Exception("La copia no superó la validación exclusiva de The Evil Within 2: " + copiedIdentity.message);
                }
                try (FileOutputStream out = new FileOutputStream(new File(staging, ".tew2-game-copy-ready"))) {
                    out.write(("bytes=" + copied + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    out.getFD().sync();
                }
                File backup = new File(games, "TheEvilWithin2.previous");
                deleteTree(backup);
                if (destination.exists() && !destination.renameTo(backup)) throw new Exception("No se pudo respaldar la copia anterior.");
                if (!staging.renameTo(destination)) {
                    if (backup.exists()) backup.renameTo(destination);
                    throw new Exception("No se pudo activar la copia local del juego.");
                }
                deleteTree(backup);
                updateRuntimeConfig(app.getFilesDir(), destination);
                callbackDone(callback, true, "Juego copiado a HOME/games/TheEvilWithin2. El original no se modificó.", destination);
            } catch (Exception e) {
                callbackDone(callback, false, "No se pudo preparar la carpeta del juego: "
                        + e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()), null);
            }
        }, "TEW2-GameFolderInstaller").start();
    }

    private static long collect(DocumentFile dir, String relative, int depth, List<Entry> entries) throws Exception {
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
                total += collect(child, path, depth + 1, entries);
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

    private static boolean containsPkr(File base) {
        File[] files = base.listFiles();
        if (files == null) return false;
        for (File file : files) {
            if (file.isFile() && file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".pkr")) return true;
        }
        return false;
    }

    private static void updateRuntimeConfig(File files, File gameDirectory) throws Exception {
        File configFile = new File(files, "runtime-config-bionic.json");
        JSONObject config = new JSONObject();
        if (configFile.isFile()) {
            try (FileInputStream in = new FileInputStream(configFile)) {
                byte[] bytes = new byte[(int) Math.min(configFile.length(), 128 * 1024)];
                int count = in.read(bytes);
                if (count > 0) config = new JSONObject(new String(bytes, 0, count, StandardCharsets.UTF_8));
            }
        }
        config.put("gameDirectory", gameDirectory.getAbsolutePath());
        config.put("gameExecutable", new File(gameDirectory, "TEW2.exe").getAbsolutePath());
        File temp = new File(files, "runtime-config-bionic.json.new");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(config.toString(2).getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (!temp.renameTo(configFile)) {
            temp.delete();
            throw new Exception("No se pudo guardar la ruta de juego en la configuración Bionic.");
        }
    }

    private static void callbackDone(Callback callback, boolean ready, String message, File directory) {
        if (callback != null) callback.onComplete(ready, message, directory);
    }

    private static String formatBytes(long bytes) {
        if (bytes >= 1024L * 1024L * 1024L) return String.format(java.util.Locale.US, "%.2f GB", bytes / (1024d * 1024d * 1024d));
        return String.format(java.util.Locale.US, "%.0f MB", bytes / (1024d * 1024d));
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteTree(child);
        }
        file.delete();
    }
}
