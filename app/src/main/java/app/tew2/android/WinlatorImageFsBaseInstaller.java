package app.tew2.android;

import android.content.Context;
import android.os.StatFs;
import android.system.Os;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;

/**
 * Stages the official Winlator-Ludashi 5.0 glibc ImageFS base archive.
 *
 * Deliberately does NOT write .winlator/.img_version: upstream also installs
 * Wine archives, driver assets, fallbacks and other components before it
 * declares ImageFS version 26 complete. The real ContainerManager stays gated.
 */
public final class WinlatorImageFsBaseInstaller {
    private static final String BASE_URL =
            "https://github.com/stevenmx2/winlator-imagefs-v2/releases/download/imagefs-zstd22-opengl-928abd3/";
    private static final String[] PARTS = {
            "imagefs.tar.zst.00", "imagefs.tar.zst.01", "imagefs.tar.zst.02"
    };
    private static final long[] PART_SIZES = {94371840L, 94371840L, 28807435L};
    private static final long ARCHIVE_SIZE = 217551115L;
    private static final String ARCHIVE_SHA256 =
            "6d2ef38912d3818d8d6deb7ced2fcd69fcd6618012e526ee6b770f313e9c40b5";
    private static final long MIN_FREE_BYTES = 3L * 1024L * 1024L * 1024L;
    private static final long MAX_EXTRACTED_BYTES = 2L * 1024L * 1024L * 1024L;
    private static final int MAX_ENTRIES = 500000;

    public interface Callback {
        void onProgress(String message);
        void onComplete(Result result);
    }

    public static final class Result {
        public final boolean staged;
        public final boolean completeImageFs;
        public final String message;
        public final File root;
        private Result(boolean staged, boolean completeImageFs, String message, File root) {
            this.staged = staged;
            this.completeImageFs = completeImageFs;
            this.message = message;
            this.root = root;
        }
    }

    private static final class PendingLink {
        final File output;
        final String target;
        PendingLink(File output, String target) { this.output = output; this.target = target; }
    }

    private WinlatorImageFsBaseInstaller() {}

    public static void install(Context context, Callback callback) {
        Context app = context.getApplicationContext();
        Executors.newSingleThreadExecutor().execute(() -> {
            Result result;
            try {
                result = installBlocking(app, callback);
            } catch (Exception error) {
                result = new Result(false, false, "ImageFS Winlator base falló: "
                        + error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage()), null);
            }
            if (callback != null) callback.onComplete(result);
        });
    }

    private static Result installBlocking(Context context, Callback callback) throws Exception {
        File root = new File(context.getFilesDir(), "imagefs");
        File marker = new File(new File(root, ".winlator"), ".img_version");
        if (marker.isFile() && "26".equals(readFirstLine(marker).trim())
                && hasCompleteWinlatorBase(root)) {
            return new Result(true, true, "ImageFS Winlator versión 26 y sus componentes base requeridos están instalados.", root);
        }
        if (marker.isFile() && "26".equals(readFirstLine(marker).trim())) {
            throw new Exception("El marcador ImageFS 26 existe, pero faltan componentes base (Zink/OpenGL o Proton). No se declarará listo.");
        }
        if (marker.isFile()) {
            throw new Exception("Ya existe un ImageFS con versión distinta; no se reemplazará automáticamente.");
        }

        // A previous successful base-only staging is reusable. More importantly,
        // never replace an unrelated/non-empty ImageFS: it may contain a user's
        // container HOME, prefixes or game data even when its version marker is absent.
        File stagedMarker = new File(root, ".tew2-winlator-imagefs-base-staged");
        if (isRecognizedBaseStage(root, stagedMarker)) {
            return new Result(true, false,
                    "ImageFS glibc base verificado mediante su marcador y SHA-256 de origen. Se conserva sin sobrescribir; todavía falta la instalación completa de Winlator.",
                    root);
        }
        if (root.exists()) {
            File[] existing = root.listFiles();
            if (existing == null || existing.length > 0) {
                throw new Exception("Ya existe un ImageFS sin marcador de base reconocido. Se conserva intacto para evitar borrar contenedores, prefijos o datos del usuario.");
            }
        }

        StatFs stat = new StatFs(context.getFilesDir().getAbsolutePath());
        if (stat.getAvailableBytes() < MIN_FREE_BYTES) {
            throw new Exception("Se requieren al menos 3 GB libres para descargar y extraer el ImageFS base.");
        }

        File work = new File(context.getCacheDir(), "winlator-imagefs-base");
        deleteTree(work);
        if (!work.mkdirs()) throw new Exception("No se pudo crear el directorio temporal.");
        File archive = new File(work, "imagefs.tar.zst");
        try {
            downloadParts(archive, callback);
            File staging = new File(context.getFilesDir(), "imagefs_staging");
            deleteTree(staging);
            if (!staging.mkdirs()) throw new Exception("No se pudo crear imagefs_staging.");
            report(callback, "Extrayendo ImageFS glibc en almacenamiento interno…");
            extract(archive, staging);
            if (!new File(staging, "usr/bin").isDirectory()
                    || !new File(staging, "usr/lib").isDirectory()
                    || !new File(staging, "etc").isDirectory()) {
                deleteTree(staging);
                throw new Exception("El archivo no contiene la estructura glibc esperada.");
            }
            File staged = new File(staging, ".tew2-winlator-imagefs-base-staged");
            try (FileOutputStream out = new FileOutputStream(staged)) {
                out.write(("source=Winlator-Ludashi 5.0\narchive_sha256=" + ARCHIVE_SHA256 + "\n")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.getFD().sync();
            }

            File backup = new File(context.getFilesDir(), "imagefs_previous");
            deleteTree(backup);
            boolean hadRoot = root.exists();
            if (hadRoot && !root.renameTo(backup)) {
                deleteTree(staging);
                throw new Exception("No se pudo respaldar el ImageFS previo.");
            }
            if (!staging.renameTo(root)) {
                if (hadRoot && backup.exists()) backup.renameTo(root);
                deleteTree(staging);
                throw new Exception("No se pudo activar la carpeta base imagefs.");
            }
            deleteTree(backup);
            return new Result(true, false,
                    "ImageFS glibc base extraído. Aún NO es una instalación Winlator completa: falta el instalador de componentes y no se creó .img_version 26.",
                    root);
        } finally {
            deleteTree(work);
        }
    }

    private static boolean isRecognizedBaseStage(File root, File marker) {
        if (!marker.isFile() || isSymlink(marker)
                || !new File(root, "usr/bin").isDirectory()
                || !new File(root, "usr/lib").isDirectory()
                || !new File(root, "etc").isDirectory()) return false;
        try (java.io.BufferedReader reader =
                     new java.io.BufferedReader(new java.io.FileReader(marker))) {
            String source = reader.readLine();
            String hash = reader.readLine();
            return "source=Winlator-Ludashi 5.0".equals(source)
                    && ("archive_sha256=" + ARCHIVE_SHA256).equals(hash)
                    && reader.readLine() == null;
        } catch (Exception invalidMarker) {
            return false;
        }
    }

    private static boolean hasCompleteWinlatorBase(File root) {
        if (!new File(root, "usr/bin").isDirectory()
                || !new File(root, "usr/lib").isDirectory()
                || !new File(root, "etc").isDirectory()) return false;
        File lib = new File(root, "usr/lib");
        String[] zinkLibraries = {
                "libGL.so", "libGL.so.1", "libGL.so.1.5.0",
                "libglapi.so", "libglapi.so.0", "libglapi.so.0.0.0",
                "libgallium-24.3.0.so"
        };
        for (String name : zinkLibraries) {
            File file = new File(lib, name);
            if (!file.isFile() || file.length() == 0) return false;
        }
        // Ludashi's bundled base Wine and this launcher’s fixed TEW2 Proton
        // profile are both required; never accept the upstream 11.0-7 default
        // as a substitute for the requested 11.0-3 runtime.
        File baseProton = new File(root, "opt/proton-11.0-7-arm64ec");
        File tew2Proton = new File(root, "opt/proton-11.0-3-arm64ec");
        File basePrefixPack = new File(baseProton, "prefixPack.txz");
        File tew2PrefixPack = new File(tew2Proton, "prefixPack.txz");
        return new File(baseProton, "bin/wine").isFile()
                && basePrefixPack.isFile() && basePrefixPack.length() > 0
                && new File(tew2Proton, "bin/wine").isFile()
                && tew2PrefixPack.isFile() && tew2PrefixPack.length() > 0;
    }

    private static void downloadParts(File archive, Callback callback) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long total = 0;
        try (FileOutputStream raw = new FileOutputStream(archive);
             BufferedOutputStream out = new BufferedOutputStream(raw)) {
            byte[] buffer = new byte[65536];
            for (int i = 0; i < PARTS.length; i++) {
                report(callback, "Descargando ImageFS Winlator: parte " + (i + 1) + " de 3…");
                HttpURLConnection connection = (HttpURLConnection) new URL(BASE_URL + PARTS[i]).openConnection();
                connection.setConnectTimeout(30000);
                connection.setReadTimeout(120000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", "TEW2-Winlator-ImageFS-Installer");
                try {
                    int code = connection.getResponseCode();
                    if (code != HttpURLConnection.HTTP_OK) throw new Exception("HTTP " + code + " en parte ImageFS " + i + ".");
                    long part = 0;
                    try (InputStream in = new BufferedInputStream(connection.getInputStream())) {
                        int count;
                        while ((count = in.read(buffer)) != -1) {
                            part += count;
                            if (part > PART_SIZES[i]) throw new Exception("La parte ImageFS supera el tamaño esperado.");
                            out.write(buffer, 0, count);
                            digest.update(buffer, 0, count);
                        }
                    }
                    if (part != PART_SIZES[i]) throw new Exception("Tamaño incorrecto en parte ImageFS " + i + ".");
                    total += part;
                    report(callback, String.format(Locale.US, "ImageFS descargado: %.1f / %.1f MB",
                            total / 1048576d, ARCHIVE_SIZE / 1048576d));
                } finally {
                    connection.disconnect();
                }
            }
            out.flush();
            raw.getFD().sync();
        }
        if (total != ARCHIVE_SIZE) throw new Exception("El tamaño total de ImageFS no coincide.");
        StringBuilder hash = new StringBuilder();
        for (byte b : digest.digest()) hash.append(String.format(Locale.US, "%02x", b & 0xff));
        if (!ARCHIVE_SHA256.equals(hash.toString())) {
            archive.delete();
            throw new Exception("SHA-256 de ImageFS incorrecto; se canceló la extracción.");
        }
    }

    private static void extract(File archive, File destination) throws Exception {
        Path root = destination.getCanonicalFile().toPath();
        List<PendingLink> links = new ArrayList<>();
        long extracted = 0;
        int entries = 0;
        try (InputStream raw = new BufferedInputStream(new FileInputStream(archive));
             ZstdCompressorInputStream zstd = new ZstdCompressorInputStream(raw);
             TarArchiveInputStream tar = new TarArchiveInputStream(zstd)) {
            TarArchiveEntry entry;
            byte[] buffer = new byte[65536];
            while ((entry = tar.getNextTarEntry()) != null) {
                if (++entries > MAX_ENTRIES) throw new Exception("ImageFS contiene demasiadas entradas.");
                if (!tar.canReadEntryData(entry)) throw new Exception("Entrada TAR no legible.");
                String name = entry.getName().replace('\\', '/');
                while (name.startsWith("./")) name = name.substring(2);
                // Some upstream TAR entries are stored as absolute paths
                // (for example /usr/lib). Rebase them beneath the private
                // staging root; traversal segments that escape remain rejected.
                while (name.startsWith("/")) name = name.substring(1);
                if (name.isEmpty() || name.equals(".")) continue;
                Path relative = java.nio.file.Paths.get(name).normalize();
                if (relative.isAbsolute() || relative.getNameCount() == 0 || relative.startsWith("..")) {
                    throw new Exception("Ruta TAR fuera de ImageFS bloqueada: " + name);
                }
                Path outputPath = root.resolve(relative).normalize();
                if (!outputPath.startsWith(root) || outputPath.equals(root)) {
                    throw new Exception("Ruta TAR fuera de ImageFS bloqueada: " + name);
                }
                File output = outputPath.toFile();
                if (entry.isDirectory()) {
                    if (!output.isDirectory() && !output.mkdirs() && !output.isDirectory()) {
                        throw new Exception("No se pudo crear directorio ImageFS.");
                    }
                    continue;
                }
                if (entry.isLink()) throw new Exception("ImageFS contiene un hard link no soportado.");
                File parent = output.getParentFile();
                if (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) {
                    throw new Exception("No se pudo crear carpeta padre de ImageFS.");
                }
                if (entry.isSymbolicLink()) {
                    String link = entry.getLinkName();
                    Path target = java.nio.file.Paths.get(link);
                    Path resolved = target.isAbsolute()
                            ? root.resolve(target.toString().replaceFirst("^/+", "")).normalize()
                            : outputPath.getParent().resolve(target).normalize();
                    if (!resolved.startsWith(root)) throw new Exception("Symlink TAR fuera de ImageFS bloqueado.");
                    links.add(new PendingLink(output, outputPath.getParent().relativize(resolved).toString()));
                    continue;
                }
                if (!entry.isFile()) throw new Exception("Tipo TAR no soportado en ImageFS.");
                extracted += entry.getSize();
                if (entry.getSize() < 0 || extracted > MAX_EXTRACTED_BYTES) {
                    throw new Exception("Tamaño extraído de ImageFS fuera del límite.");
                }
                try (FileOutputStream file = new FileOutputStream(output);
                     BufferedOutputStream out = new BufferedOutputStream(file)) {
                    int count;
                    while ((count = tar.read(buffer)) != -1) out.write(buffer, 0, count);
                    out.flush();
                    file.getFD().sync();
                }
                int mode = (int) (entry.getMode() & 0777);
                if (mode != 0) Os.chmod(output.getAbsolutePath(), mode);
            }
        }
        for (PendingLink link : links) {
            if (link.output.exists() || isSymlink(link.output)) throw new Exception("Colisión al crear symlink ImageFS.");
            File parent = link.output.getParentFile();
            if (!parent.getCanonicalFile().toPath().startsWith(root)) {
                throw new Exception("Directorio padre de symlink ImageFS fuera del destino.");
            }
            Os.symlink(link.target, link.output.getAbsolutePath());
        }
    }

    private static boolean isSymlink(File file) {
        try { return android.system.OsConstants.S_ISLNK(Os.lstat(file.getAbsolutePath()).st_mode); }
        catch (Exception ignored) { return false; }
    }

    private static String readFirstLine(File file) throws Exception {
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(file))) {
            String line = reader.readLine();
            return line == null ? "" : line;
        }
    }

    private static void report(Callback callback, String message) {
        if (callback != null) callback.onProgress(message);
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists() && !isSymlink(file)) return;
        if (file.isDirectory() && !isSymlink(file)) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteTree(child);
        }
        file.delete();
    }
}
