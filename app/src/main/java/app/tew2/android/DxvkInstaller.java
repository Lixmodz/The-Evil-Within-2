package app.tew2.android;

import android.content.Context;
import android.net.Uri;

import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream;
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
    private static final String VERSION = "2.3.1-gplasync";
    private static final String PACKAGE_URL = "https://github.com/StevenMXZ/Winlator-Contents/raw/refs/heads/main/DXVK/dxvk-2.3.1-gplasync.wcp";
    // Same upstream file through the raw host, used only if GitHub's redirect endpoint fails.
    private static final String PACKAGE_FALLBACK_URL = "https://raw.githubusercontent.com/StevenMXZ/Winlator-Contents/refs/heads/main/DXVK/dxvk-2.3.1-gplasync.wcp";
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
        File marker = new File(destination, ".tew2-dxvk-staged");
        if (d3d11.isFile() && dxgi.isFile() && marker.isFile()
                && isInstalledInWinlator(context)) {
            return new Result(true, "DXVK " + VERSION + " está instalado como contenido Winlator y listo para activarse en el contenedor.");
        }

        File work = new File(context.getCacheDir(), "dxvk-" + VERSION);
        deleteTree(work);
        if (!work.mkdirs() && !work.isDirectory()) throw new Exception("No se pudo crear el área temporal.");
        File archive = new File(work, "dxvk-2.3.1-gplasync.wcp");
        report(callback, "Descargando DXVK " + VERSION + " desde Winlator-Contents…");
        download(archive, callback);
        if (archive.length() <= 0) throw new Exception("El paquete DXVK está vacío.");
        String actual = sha256(archive);
        // No trusted checksum is published for this release asset; retain the computed digest for provenance.

        File staging = new File(work, "staging");
        File x64 = new File(staging, "x64");
        if (!x64.mkdirs() && !x64.isDirectory()) throw new Exception("No se pudo crear la carpeta x64.");
        Set<String> extracted = new HashSet<>();
        long extractedBytes = 0;
        int archiveEntries = 0;
        int architectureEntries = 0;
        int dllEntries = 0;
        StringBuilder diagnosticPaths = new StringBuilder();
        report(callback, "Descarga DXVK recibida. Extrayendo bibliotecas x64…");
        try (InputStream raw = new BufferedInputStream(new FileInputStream(archive));
             InputStream gzip = new ZstdCompressorInputStream(raw);
             TarArchiveInputStream tar = new TarArchiveInputStream(gzip)) {
            TarArchiveEntry entry;
            byte[] buffer = new byte[32768];
            while ((entry = tar.getNextTarEntry()) != null) {
                archiveEntries++;
                if (!tar.canReadEntryData(entry) || !entry.isFile()) continue;
                String path = entry.getName().replace('\\', '/');
                String lowerPath = path.toLowerCase(Locale.US);
                if ((lowerPath.endsWith("d3d11.dll") || lowerPath.endsWith("dxgi.dll")
                        || lowerPath.contains("x64") || lowerPath.contains("x86_64"))
                        && diagnosticPaths.length() < 1800) {
                    diagnosticPaths.append(path).append(" [").append(entry.getSize()).append(" bytes]; ");
                }
                String[] parts = path.split("/");
                int archIndex = -1;
                for (int i = 0; i < parts.length - 1; i++) {
                    String segment = parts[i].toLowerCase(Locale.US);
                    // Winlator WCP packages use both x64/ and x64-windows/ layouts.
                    // In Winlator WCP packages, system32 contains 64-bit DLLs
                    // and syswow64 contains 32-bit DLLs (Windows naming convention).
                    if (segment.equals("x64") || segment.equals("x64-windows")
                            || segment.equals("x86_64") || segment.equals("x86_64-windows")
                            || segment.equals("system32")) {
                        archIndex = i;
                    }
                }
                // Some WCP builds add one or more subdirectories below the architecture
                // folder (for example x64/dlls/). Match the architecture segment anywhere
                // in the path and identify DLLs by their final path component.
                if (archIndex < 0) continue;
                architectureEntries++;
                String originalName = parts[parts.length - 1];
                if (!originalName.toLowerCase(Locale.US).endsWith(".dll")) continue;
                dllEntries++;
                String lowerName = originalName.toLowerCase(Locale.US);
                // Keep required DLL names canonical regardless of archive path/case.
                String filename = (lowerName.equals("d3d11.dll") || lowerName.equals("dxgi.dll"))
                        ? lowerName : originalName;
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
            throw new Exception("DXVK diagnóstico: entradas=" + archiveEntries
                    + ", rutasArquitectura=" + architectureEntries + ", DLLx64=" + dllEntries
                    + ", nombresDetectados=[" + extracted + "], rutas=[" + diagnosticPaths + "]");
        }

        JSONObject profile = new JSONObject();
        profile.put("component", "DXVK");
        profile.put("version", VERSION);
        profile.put("architecture", "x86_64");
        profile.put("source", "StevenMXZ/Winlator-Contents");
        profile.put("archiveSha256", actual);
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
        try (FileOutputStream out = new FileOutputStream(new File(destination, ".tew2-dxvk-staged"))) {
            out.write((VERSION + "\nsha256=" + actual + "\n").getBytes(StandardCharsets.UTF_8));
        }
        report(callback, "Registrando DXVK como contenido oficial del motor Winlator…");
        installIntoWinlator(context, archive);
        deleteTree(backup);
        deleteTree(work);
        return new Result(true, "DXVK " + VERSION + " validado e instalado en el gestor de contenidos Winlator (" + extracted.size() + " DLL x64).");
    }

    private static void download(File destination, Callback callback) throws Exception {
        String[] sources = new String[] { PACKAGE_URL, PACKAGE_FALLBACK_URL };
        Exception lastError = null;
        File partial = new File(destination.getParentFile(), destination.getName() + ".part");
        for (String source : sources) {
            HttpURLConnection connection = null;
            try {
                if (partial.exists()) partial.delete();
                report(callback, "Conectando con el servidor de DXVK…");
                connection = (HttpURLConnection) new URL(source).openConnection();
                connection.setConnectTimeout(30000);
                connection.setReadTimeout(180000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestMethod("GET");
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) TEW2-DXVKInstaller");
                connection.setRequestProperty("Accept", "application/octet-stream, */*");
                int status = connection.getResponseCode();
                if (status != HttpURLConnection.HTTP_OK) {
                    throw new Exception("servidor respondió HTTP " + status);
                }
                long total = connection.getContentLengthLong();
                if (total > 0 && total > 128L * 1024L * 1024L) {
                    throw new Exception("el paquete supera el límite de descarga");
                }
                long received = 0;
                try (InputStream in = new BufferedInputStream(connection.getInputStream());
                     OutputStream out = new BufferedOutputStream(new FileOutputStream(partial))) {
                    byte[] buffer = new byte[32768];
                    int n;
                    while ((n = in.read(buffer)) != -1) {
                        out.write(buffer, 0, n);
                        received += n;
                        if (received > 128L * 1024L * 1024L) {
                            throw new Exception("la descarga supera el límite permitido");
                        }
                        if (total > 0) report(callback, "Descargando DXVK… " + Math.min(100, received * 100L / total) + "%");
                    }
                }
                if (received < 4) throw new Exception("el servidor devolvió un archivo incompleto");
                try (InputStream check = new FileInputStream(partial)) {
                    int a = check.read(), b = check.read(), d = check.read(), e = check.read();
                    if (a != 0x28 || b != 0xB5 || d != 0x2F || e != 0xFD) {
                        throw new Exception("el archivo recibido no tiene formato WCP/Zstandard");
                    }
                }
                if (destination.exists()) destination.delete();
                if (!partial.renameTo(destination)) throw new Exception("no se pudo guardar el archivo descargado");
                report(callback, "DXVK descargado correctamente.");
                return;
            } catch (Exception error) {
                lastError = error;
                partial.delete();
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        throw new Exception("No se pudo descargar DXVK desde los dos accesos del mismo repositorio: "
                + (lastError == null ? "error desconocido" : lastError.getMessage()));
    }

    private static boolean isInstalledInWinlator(Context context) {
        try {
            ContentsManager manager = new ContentsManager(context);
            manager.syncContents();
            ContentProfile profile = manager.getProfileByEntryName("dxvk-" + VERSION);
            return profile != null && profile.remoteUrl == null
                    && profile.type == ContentProfile.ContentType.CONTENT_TYPE_DXVK;
        } catch (Exception ignored) {
            return false;
        }
    }

    /**
     * Imports the original WCP through Winlator's own trust/profile validation.
     * This registers the component under files/contents/DXVK so XServer can
     * apply its declared system32/syswow64 targets at game launch.
     */
    private static void installIntoWinlator(Context context, File archive) throws Exception {
        ContentsManager manager = new ContentsManager(context);
        manager.syncContents();

        ContentProfile installed = manager.getProfileByEntryName("dxvk-" + VERSION);
        if (installed != null && installed.remoteUrl == null
                && installed.type == ContentProfile.ContentType.CONTENT_TYPE_DXVK) {
            return;
        }

        final ContentProfile[] imported = new ContentProfile[1];
        final Exception[] importFailure = new Exception[1];
        manager.extraContentFile(Uri.fromFile(archive), null,
                new ContentsManager.OnInstallFinishedCallback() {
                    @Override public void onFailed(ContentsManager.InstallFailedReason reason, Exception error) {
                        importFailure[0] = new Exception("Winlator rechazó el paquete DXVK (" + reason + ").",
                                error);
                    }

                    @Override public void onSucceed(ContentProfile profile) {
                        imported[0] = profile;
                    }
                });

        if (importFailure[0] != null) throw importFailure[0];
        if (imported[0] == null
                || imported[0].type != ContentProfile.ContentType.CONTENT_TYPE_DXVK
                || !VERSION.equals(imported[0].verName)) {
            throw new Exception("El WCP no declara el perfil DXVK " + VERSION + " esperado.");
        }

        final boolean[] saved = new boolean[1];
        final Exception[] saveFailure = new Exception[1];
        manager.finishInstallContent(imported[0], new ContentsManager.OnInstallFinishedCallback() {
            @Override public void onFailed(ContentsManager.InstallFailedReason reason, Exception error) {
                saveFailure[0] = new Exception("No se pudo registrar DXVK en Winlator (" + reason + ").",
                        error);
            }

            @Override public void onSucceed(ContentProfile profile) {
                saved[0] = true;
            }
        });
        if (saveFailure[0] != null) throw saveFailure[0];
        manager.syncContents();
        ContentProfile verified = manager.getProfileByEntryName("dxvk-" + VERSION);
        if (!saved[0] || verified == null || verified.remoteUrl != null
                || verified.type != ContentProfile.ContentType.CONTENT_TYPE_DXVK) {
            throw new Exception("DXVK no aparece como contenido local instalado en Winlator.");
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
