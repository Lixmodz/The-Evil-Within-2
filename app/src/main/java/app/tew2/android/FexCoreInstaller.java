package app.tew2.android;

import android.content.Context;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;
import org.json.JSONArray;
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
import java.util.Locale;
import java.util.concurrent.Executors;

public final class FexCoreInstaller {
    private static final String VERSION = "2611-ae495b971";
    private static final String URL_WCP = "https://github.com/Lixmodz/The-Evil-Within-2/releases/download/runtime-v1/FEXCore-2611-ae495b971.wcp";
    private static final String SHA256 = "fecfa1e86341185a91d6830371fcbc9f512a40b0fff7f3d8ed1ff0d4d55485e1";
    private static final String[] DLLS = {"libarm64ecfex.dll", "libwow64fex.dll"};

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

    private FexCoreInstaller() {}

    public static void install(Context context, Callback callback) {
        Context app = context.getApplicationContext();
        Executors.newSingleThreadExecutor().execute(() -> {
            Result result;
            try {
                result = installBlocking(app, callback);
            } catch (Exception e) {
                result = new Result(false, "FEXCore no se pudo preparar: " + e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()));
            }
            if (callback != null) callback.onComplete(result);
        });
    }

    private static Result installBlocking(Context context, Callback callback) throws Exception {
        File componentRoot = new File(context.getFilesDir(), "installed_components/fexcore/" + VERSION);
        File arm64ec = new File(componentRoot, "system32/libarm64ecfex.dll");
        File wow64 = new File(componentRoot, "system32/libwow64fex.dll");
        if (arm64ec.isFile() && wow64.isFile() && new File(componentRoot, "profile.json").isFile()) {
            return new Result(true, "FEXCore " + VERSION + " ya está descargado y verificado; queda pendiente activarlo en un prefijo Wine.");
        }

        File work = new File(context.getCacheDir(), "fexcore-" + VERSION);
        deleteRecursively(work);
        if (!work.mkdirs() && !work.isDirectory()) throw new Exception("No se pudo crear el área temporal.");
        File archive = new File(work, "FEXCore.wcp");
        report(callback, "Descargando FEXCore " + VERSION + "…");
        download(archive, callback);
        String actualHash = sha256(archive);
        if (!SHA256.equalsIgnoreCase(actualHash)) {
            deleteRecursively(work);
            throw new Exception("SHA-256 no coincide; paquete rechazado por seguridad.");
        }
        report(callback, "SHA-256 correcto. Validando el perfil y las DLL de FEXCore…");

        File staging = new File(work, "staging");
        if (!staging.mkdirs() && !staging.isDirectory()) throw new Exception("No se pudo crear el área de extracción.");
        String profile = null;
        try (InputStream raw = new BufferedInputStream(new FileInputStream(archive));
             InputStream xz = new XZCompressorInputStream(raw);
             TarArchiveInputStream tar = new TarArchiveInputStream(xz)) {
            TarArchiveEntry entry;
            while ((entry = tar.getNextTarEntry()) != null) {
                if (!tar.canReadEntryData(entry) || entry.isDirectory()) continue;
                String name = entry.getName().replace('\\', '/');
                if (name.equals("profile.json")) {
                    profile = readText(tar, 65536);
                } else if (name.equals("system32/libarm64ecfex.dll") || name.equals("system32/libwow64fex.dll")) {
                    File out = new File(staging, name);
                    File parent = out.getParentFile();
                    if (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) throw new Exception("No se pudo crear system32.");
                    copy(tar, new FileOutputStream(out));
                }
            }
        }

        if (profile == null) throw new Exception("El WCP no contiene profile.json.");
        JSONObject manifest = new JSONObject(profile);
        if (!"FEXCore".equalsIgnoreCase(manifest.optString("type", ""))) throw new Exception("El tipo de componente del perfil no es FEXCore.");
        String declaredVersion = manifest.optString("versionName", "");
        if (!declaredVersion.endsWith(VERSION)) throw new Exception("La versión declarada no coincide con el paquete solicitado.");
        JSONArray files = manifest.optJSONArray("files");
        if (files == null || files.length() != 2) throw new Exception("El perfil FEXCore no declara los dos archivos esperados.");
        for (String dll : DLLS) {
            File file = new File(staging, "system32/" + dll);
            if (!file.isFile() || file.length() < 1024) throw new Exception("Falta una DLL válida: " + dll);
        }

        File finalParent = componentRoot.getParentFile();
        if (!finalParent.isDirectory() && !finalParent.mkdirs() && !finalParent.isDirectory()) throw new Exception("No se pudo crear el almacén de componentes.");
        deleteRecursively(componentRoot);
        if (!staging.renameTo(componentRoot)) throw new Exception("No se pudo guardar el componente FEXCore.");
        try (FileOutputStream out = new FileOutputStream(new File(componentRoot, "profile.json"))) {
            out.write(profile.getBytes(StandardCharsets.UTF_8));
        }
        deleteRecursively(work);
        return new Result(true, "FEXCore " + VERSION + " descargado, SHA-256 verificado y preparado. Aún no está activo: falta crear el prefijo Wine e instalar allí sus DLL.");
    }

    private static void download(File destination, Callback callback) throws Exception {
        Exception primaryFailure;
        try {
            downloadFrom(URL_WCP, destination, callback, false);
            return;
        } catch (Exception e) {
            primaryFailure = e;
            if (destination.exists()) destination.delete();
        }

        // GitHub's release browser URL can intermittently return 404 to
        // Android clients. Retry the same immutable release asset via API.
        String apiAssetUrl = "https://api.github.com/repos/Lixmodz/The-Evil-Within-2/releases/assets/966685405";
        try {
            downloadFrom(apiAssetUrl, destination, callback, true);
        } catch (Exception fallbackFailure) {
            if (destination.exists()) destination.delete();
            throw new Exception("Descarga FEXCore falló por ambas rutas. Principal: "
                    + primaryFailure.getMessage() + "; alternativa GitHub API: "
                    + fallbackFailure.getMessage());
        }
    }

    private static void downloadFrom(String source, File destination, Callback callback,
                                     boolean apiAsset) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(source).openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(90000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "TEW2-Android-FEXCoreInstaller");
        if (apiAsset) connection.setRequestProperty("Accept", "application/octet-stream");
        try {
            int status = connection.getResponseCode();
            if (status != 200) throw new Exception("HTTP " + status + " en " + source);
            long total = connection.getContentLengthLong();
            long received = 0;
            try (InputStream in = new BufferedInputStream(connection.getInputStream());
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(destination))) {
                byte[] buffer = new byte[32768];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                    received += n;
                    if (total > 0) report(callback, "Descargando FEXCore… " + Math.min(100, (received * 100L) / total) + "%");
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

    private static String readText(InputStream in, int limit) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (out.size() + n > limit) throw new Exception("profile.json excede el tamaño permitido.");
            out.write(buffer, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void copy(InputStream in, OutputStream output) throws Exception {
        try (OutputStream out = new BufferedOutputStream(output)) {
            byte[] buffer = new byte[32768];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
        }
    }

    private static void report(Callback callback, String message) {
        if (callback != null) callback.onProgress(message);
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }
}
