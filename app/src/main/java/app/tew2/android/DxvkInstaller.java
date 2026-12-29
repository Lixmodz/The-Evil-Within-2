package app.tew2.android;

import android.content.Context;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;

/** Downloads and validates the pinned DXVK archive. It stages files only; it does not activate Wine overrides. */
public final class DxvkInstaller {
    private static final String VERSION = "2.6.1";
    private static final String PACKAGE_URL = "https://github.com/Lixmodz/The-Evil-Within-2/releases/download/runtime-v1/dxvk-2.6.1.tar.gz";
    private static final String SHA256 = "7ee0bef415910c943d3bda47d9d6821b9c8ca7a74f1e9f6151707d268cf3ce7f";
    private static final long PACKAGE_SIZE = 10312443L;
    private static final long MAX_EXTRACTED_BYTES = 256L * 1024L * 1024L;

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

    private DxvkInstaller() {}

    public static void install(Context context, Callback callback) {
        Context app = context.getApplicationContext();
        Executors.newSingleThreadExecutor().execute(() -> {
            Result result;
            try {
                result = installBlocking(app, callback);
            } catch (Exception error) {
                result = new Result(false, "DXVK no se pudo preparar: " + error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage()));
            }
            if (callback != null) callback.onComplete(result);
        });
    }

    private static Result installBlocking(Context context, Callback callback) throws Exception {
        File destination = new File(context.getFilesDir(), "installed_components/dxvk/" + VERSION);
        File d3d11 = new File(destination, "x64/d3d11.dll");
        File dxgi = new File(destination, "x64/dxgi.dll");
        File marker = new File(destination, ".tew2-dxvk-verified");
        if (d3d11.isFile() && dxgi.isFile() && marker.isFile()) {
            return new Result(true, "DXVK " + VERSION + " ya está preparado y verificado. Falta conectarlo al prefijo Wine.");
        }

        File work = new File(context.getCacheDir(), "dxvk-" + VERSION);
        deleteTree(work);
        if (!work.mkdirs() && !work.isDirectory()) throw new Exception("No se pudo crear el área temporal.");
        File archive = new File(work, "dxvk.tar.gz");
        report(callback, "Descargando DXVK " + VERSION + " desde runtime-v1…");
        download(archive, callback);
        if (archive.length() != PACKAGE_SIZE) throw new Exception("El tamaño del paquete DXVK no coincide.");
        String actual = sha256(archive);
        if (!SHA256.equalsIgnoreCase(actual)) throw new Exception("SHA-256 de DXVK incorrecto; paquete rechazado.");

        File staging = new File(work, "staging");
        File x64 = new File(staging, "x64");
        if (!x64.mkdirs() && !x64.isDirectory()) throw new Exception("No se pudo crear la carpeta x64.");
        Set<String> extracted = new HashSet<>();
        long extractedBytes = 0;
        report(callback, "DXVK verificado. Extrayendo bibliotecas x64…");
        try (InputStream raw = new BufferedInputStream(new FileInputStream(archive));
             InputStream gzip = new GzipCompressorInputStream(raw);
             TarArchiveInputStream tar = new TarArchiveInputStream(gzip)) {
            TarArchiveEntry entry;
            byte[] buffer = new byte[32768];
            while ((entry = tar.getNextTarEntry()) != null) {
                if (!tar.canReadEntryData(entry) || !entry.isFile()) continue;
                String path = entry.getName().replace('\\', '/');
                String normalized = "/" + path;
                int markerIndex = normalized.lastIndexOf("/x64/");
                if (markerIndex < 0) continue;
                String filename = normalized.substring(markerIndex + 5);
                if (filename.contains("/") || !filename.toLowerCase(Locale.US).endsWith(".dll")) continue;
                if (entry.getSize() < 1 || entry.getSize() > 64L * 1024L * 1024L) throw new Exception("Una biblioteca DXVK tiene un tamaño no permitido.");
                extractedBytes += entry.getSize();
                if (extractedBytes > MAX_EXTRACTED_BYTES) throw new Exception("El contenido extraído supera el límite de seguridad.");
                if (!extracted.add(filename.toLowerCase(Locale.US))) throw new Exception("El archivo DXVK contiene DLL duplicadas.");
                File output = new File(x64, filename);
                try (OutputStream out = new BufferedOutputStream(new FileOutputStream(output))) {
                    int count;
                    while ((count = tar.read(buffer)) != -1) out.write(buffer, 0, count);
                }
                if (output.length() != entry.getSize()) throw new Exception("Una DLL DXVK quedó incompleta: " + filename);
            }
        }
        if (!new File(x64, "d3d11.dll").isFile() || !new File(x64, "dxgi.dll").isFile()) {
            throw new Exception("El archivo no contiene las bibliotecas x64 d3d11.dll y dxgi.dll requeridas.");
        }

        JSONObject profile = new JSONObject();
        profile.put("component", "DXVK");
        profile.put("version", VERSION);
        profile.put("architecture", "x86_64");
        profile.put("source", "runtime-v1");
        profile.put("archiveSha256", SHA256);
        profile.put("activation", "pending-wine-prefix");
        try (FileOutputStream out = new FileOutputStream(new File(staging, "profile.json"))) {
            out.write(profile.toString(2).getBytes(StandardCharsets.UTF_8));
        }

        File parent = destination.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) throw new Exception("No se pudo crear el almacén DXVK.");
        File backup = new File(parent, VERSION + ".old");
        deleteTree(backup);
        if (destination.exists() && !destination.renameTo(backup)) throw new Exception("No se pudo respaldar DXVK anterior.");
        if (!staging.renameTo(destination)) {
            if (backup.exists()) backup.renameTo(destination);
            throw new Exception("No se pudo guardar DXVK.");
        }
        try (FileOutputStream out = new FileOutputStream(new File(destination, ".tew2-dxvk-verified"))) {
            out.write((VERSION + "\nsha256=" + SHA256 + "\n").getBytes(StandardCharsets.UTF_8));
        }
        deleteTree(backup);
        deleteTree(work);
        return new Result(true, "DXVK " + VERSION + " verificado y preparado (" + extracted.size() + " DLL x64). Aún falta instalarlo en el prefijo Bionic/Wine.");
    }

    private static void download(File destination, Callback callback) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(PACKAGE_URL).openConnection();
        connection.setConnectTimeout(25000);
        connection.setReadTimeout(120000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "TEW2-Android-DXVKInstaller");
        try {
            int status = connection.getResponseCode();
            if (status != 200) throw new Exception("Descarga DXVK HTTP " + status + ".");
            long total = connection.getContentLengthLong();
            if (total > 0 && total != PACKAGE_SIZE) throw new Exception("El servidor anunció un tamaño inesperado para DXVK.");
            long received = 0;
            try (InputStream in = new BufferedInputStream(connection.getInputStream());
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(destination))) {
                byte[] buffer = new byte[32768];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                    received += n;
                    if (total > 0) report(callback, "Descargando DXVK… " + Math.min(100, received * 100L / total) + "%");
                }
            }
        } finally {
            connection.disconnect();
        }
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[32768];
            int n;
            while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n);
        }
        StringBuilder value = new StringBuilder();
        for (byte b : digest.digest()) value.append(String.format(Locale.US, "%02x", b & 255));
        return value.toString();
    }

    private static void report(Callback callback, String message) {
        if (callback != null) callback.onProgress(message);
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
