package app.tew2.android;

import android.content.Context;
import android.os.StatFs;
import android.system.Os;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

/**
 * Installs only the isolated GameNative Bionic base image.
 * It never touches the existing Winlator/glibc RootFS and does not claim that
 * guest libraries, Proton activation, a Wine prefix, or game launch are ready.
 */
public final class BionicImageFsInstaller {
    private static final String FILE_NAME = "imagefs_bionic.txz";
    private static final String PRIMARY_URL = "https://downloads.gamenative.app/" + FILE_NAME;
    private static final String FALLBACK_URL = "https://pub-9fcd5294bd0d4b85a9d73615bf98f3b5.r2.dev/" + FILE_NAME;
    private static final long MIN_FREE_BYTES = 3L * 1024L * 1024L * 1024L;
    private static final long MAX_ARCHIVE_BYTES = 2L * 1024L * 1024L * 1024L;
    private static final long MAX_EXTRACTED_BYTES = 6L * 1024L * 1024L * 1024L;
    private static final int MAX_ENTRIES = 500000;

    public interface Callback {
        void onProgress(String message);
        void onComplete(Result result);
    }

    public static final class Result {
        public final boolean staged;
        public final String message;
        Result(boolean staged, String message) {
            this.staged = staged;
            this.message = message;
        }
    }

    private BionicImageFsInstaller() {}

    public static void install(Context context, Callback callback) {
        Context app = context.getApplicationContext();
        Executors.newSingleThreadExecutor().execute(() -> {
            Result result;
            try {
                result = installBlocking(app, callback);
            } catch (Exception e) {
                result = new Result(false, "Bionic ImageFS no se pudo preparar: "
                        + e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()));
            }
            if (callback != null) callback.onComplete(result);
        });
    }

    private static Result installBlocking(Context context, Callback callback) throws Exception {
        File root = new File(context.getFilesDir(), "imagefs_bionic");
        File marker = new File(root, ".tew2-bionic-imagefs-staged");
        if (isBaseImageValid(root, marker)) {
            return new Result(true, "ImageFS Bionic base ya está extraído en imagefs_bionic.");
        }

        StatFs stat = new StatFs(context.getFilesDir().getAbsolutePath());
        if (stat.getAvailableBytes() < MIN_FREE_BYTES) {
            throw new Exception("Se requieren al menos 3 GB libres para descargar y extraer ImageFS Bionic sin tocar el RootFS existente.");
        }

        File work = new File(context.getCacheDir(), "bionic-imagefs-setup");
        deleteTree(work);
        if (!work.mkdirs() && !work.isDirectory()) throw new Exception("No se pudo crear el área temporal.");
        File archive = new File(work, FILE_NAME);
        try {
            report(callback, "Descargando ImageFS Bionic oficial de GameNative…");
            download(PRIMARY_URL, archive, callback);
        } catch (Exception primary) {
            archive.delete();
            report(callback, "Servidor principal no disponible; intentando servidor alternativo…");
            download(FALLBACK_URL, archive, callback);
        }

        if (!archive.isFile() || archive.length() < 1024 || archive.length() > MAX_ARCHIVE_BYTES) {
            throw new Exception("Tamaño del archivo ImageFS no válido.");
        }

        File staging = new File(context.getFilesDir(), "imagefs_bionic_staging");
        deleteTree(staging);
        if (!staging.mkdirs() && !staging.isDirectory()) throw new Exception("No se pudo crear el directorio Bionic temporal.");
        report(callback, "Extrayendo ImageFS Bionic en un directorio independiente…");
        extract(archive, staging);

        if (!new File(staging, "usr").isDirectory()
                || !new File(staging, "usr/bin").isDirectory()
                || !new File(staging, "usr/lib").isDirectory()
                || !new File(staging, "etc").isDirectory()) {
            deleteTree(staging);
            throw new Exception("La imagen extraída no contiene la estructura Bionic esperada.");
        }

        File stagedMarker = new File(staging, ".tew2-bionic-imagefs-staged");
        try (FileOutputStream out = new FileOutputStream(stagedMarker)) {
            out.write(("source=GameNative imagefs_bionic.txz\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.flush();
            out.getFD().sync();
        }
        // Replace atomically: keep the previous image until the staged image is in place.
        File backup = new File(context.getFilesDir(), "imagefs_bionic_previous");
        deleteTree(backup);
        boolean hadPrevious = root.exists();
        if (hadPrevious && !root.renameTo(backup)) {
            deleteTree(staging);
            throw new Exception("No se pudo respaldar la ImageFS Bionic anterior.");
        }
        if (!staging.renameTo(root)) {
            if (hadPrevious && backup.exists() && !backup.renameTo(root)) {
                throw new Exception("Falló la instalación y no se pudo restaurar la ImageFS anterior.");
            }
            deleteTree(staging);
            throw new Exception("No se pudo mover ImageFS Bionic a su ubicación final.");
        }
        if (!isBaseImageValid(root, marker)) {
            deleteTree(root);
            if (hadPrevious && backup.exists()) backup.renameTo(root);
            throw new Exception("La comprobación final de ImageFS Bionic falló.");
        }
        deleteTree(backup);
        deleteTree(work);
        return new Result(true, "ImageFS Bionic base extraído correctamente. Aún faltan redirect/extras, enlaces de Proton, prefijo Wine y activación de FEX/DXVK.");
    }

    private static boolean isBaseImageValid(File root, File marker) {
        return marker.isFile()
                && new File(root, "usr/bin").isDirectory()
                && new File(root, "usr/lib").isDirectory()
                && new File(root, "etc").isDirectory();
    }

    private static void download(String address, File destination, Callback callback) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(30000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "TEW2-Android/0.6");
        try {
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("HTTP " + code + " al descargar ImageFS.");
            long declared = connection.getContentLengthLong();
            if (declared > MAX_ARCHIVE_BYTES) throw new Exception("ImageFS supera el límite de descarga permitido.");
            long total = 0;
            byte[] buffer = new byte[65536];
            try (InputStream in = new BufferedInputStream(connection.getInputStream());
                 FileOutputStream raw = new FileOutputStream(destination);
                 BufferedOutputStream out = new BufferedOutputStream(raw)) {
                int read;
                while ((read = in.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_ARCHIVE_BYTES) throw new Exception("La descarga de ImageFS superó el límite permitido.");
                    out.write(buffer, 0, read);
                    if (declared > 0) report(callback, "Descargando ImageFS Bionic… " + Math.min(99, (int)(total * 100 / declared)) + "%");
                }
                out.flush();
                raw.getFD().sync();
            }
            if (declared > 0 && total != declared) throw new Exception("La descarga de ImageFS quedó incompleta.");
        } finally {
            connection.disconnect();
        }
    }

    private static final class PendingSymlink {
        final File output;
        final String relativeTarget;
        PendingSymlink(File output, String relativeTarget) {
            this.output = output;
            this.relativeTarget = relativeTarget;
        }
    }

    private static void extract(File archive, File destination) throws Exception {
        Path root = destination.getCanonicalFile().toPath();
        long totalBytes = 0;
        int entries = 0;
        List<PendingSymlink> links = new ArrayList<>();
        // Extract regular files first. Creating archive symlinks immediately could let a later
        // TAR entry write through a symlinked parent before the archive has been validated.
        try (InputStream raw = new BufferedInputStream(new FileInputStream(archive));
             InputStream xz = new XZCompressorInputStream(raw);
             TarArchiveInputStream tar = new TarArchiveInputStream(xz)) {
            TarArchiveEntry entry;
            byte[] buffer = new byte[32768];
            while ((entry = tar.getNextTarEntry()) != null) {
                if (++entries > MAX_ENTRIES) throw new Exception("ImageFS contiene demasiadas entradas.");
                if (!tar.canReadEntryData(entry)) throw new Exception("Entrada TAR no legible.");
                String name = entry.getName().replace('\\', '/');
                while (name.startsWith("./")) name = name.substring(2);
                if (name.isEmpty() || name.equals(".")) continue;
                Path output = root.resolve(name).normalize();
                if (!output.startsWith(root)) throw new Exception("Ruta TAR fuera de ImageFS rechazada.");
                File out = output.toFile();
                if (entry.isDirectory()) {
                    if (!out.isDirectory() && !out.mkdirs() && !out.isDirectory()) throw new Exception("No se pudo crear un directorio de ImageFS.");
                    continue;
                }
                if (entry.isLink()) throw new Exception("La imagen contiene un hardlink no soportado; instalación detenida.");
                File parent = out.getParentFile();
                if (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) throw new Exception("No se pudo crear un directorio padre.");
                if (entry.isSymbolicLink()) {
                    String target = entry.getLinkName();
                    Path linkTarget;
                    if (target.startsWith("/")) linkTarget = root.resolve(target.substring(1)).normalize();
                    else linkTarget = output.getParent().resolve(target).normalize();
                    if (!linkTarget.startsWith(root)) throw new Exception("Enlace simbólico fuera de ImageFS rechazado.");
                    String relative = output.getParent().relativize(linkTarget).toString();
                    links.add(new PendingSymlink(out, relative));
                    continue;
                }
                if (!entry.isFile()) continue;
                if (entry.getSize() < 0) throw new Exception("Tamaño de entrada TAR inválido.");
                totalBytes += entry.getSize();
                if (totalBytes > MAX_EXTRACTED_BYTES) throw new Exception("ImageFS supera el límite de extracción permitido.");
                try (FileOutputStream rawOut = new FileOutputStream(out);
                     BufferedOutputStream outStream = new BufferedOutputStream(rawOut)) {
                    int read;
                    while ((read = tar.read(buffer)) != -1) outStream.write(buffer, 0, read);
                    outStream.flush();
                    rawOut.getFD().sync();
                }
                int mode = (int)(entry.getMode() & 0777);
                if (mode != 0) Os.chmod(out.getAbsolutePath(), mode);
            }
        }
        for (PendingSymlink link : links) {
            if (link.output.exists() || android.system.OsConstants.S_ISLNK(mode(link.output))) {
                throw new Exception("La imagen contiene rutas duplicadas o colisionadas.");
            }
            File parent = link.output.getParentFile();
            Path canonicalParent = parent.getCanonicalFile().toPath();
            if (!canonicalParent.startsWith(root)) throw new Exception("Directorio padre de enlace fuera de ImageFS rechazado.");
            Os.symlink(link.relativeTarget, link.output.getAbsolutePath());
        }
    }

    private static void report(Callback callback, String message) {
        if (callback != null) callback.onProgress(message);
    }

    private static void deleteTree(File file) {
        if (file == null) return;
        int fileMode = mode(file);
        if (fileMode == 0) return;
        if (android.system.OsConstants.S_ISDIR(fileMode)
                && !android.system.OsConstants.S_ISLNK(fileMode)) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteTree(child);
        }
        file.delete();
    }

    private static int mode(File file) {
        try { return Os.lstat(file.getAbsolutePath()).st_mode; }
        catch (Exception ignored) { return 0; }
    }
}
