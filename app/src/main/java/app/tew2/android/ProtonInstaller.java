package app.tew2.android;

import android.content.Context;
import android.os.StatFs;
import android.system.Os;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;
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
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;

public final class ProtonInstaller {
    private static final String VERSION = "11.0-3-arm64ec";
    private static final String PACKAGE_URL = "https://github.com/GameNative/proton-wine/releases/download/proton-11.0-3-20261226/proton-11.0-3-arm64ec.wcp";
    private static final String SHA256 = "10891c3fd67ee563871c6533da59c091fcbf4245f59dfc4702354949fc37a4e6";
    private static final long PACKAGE_SIZE = 118642731L;
    private static final long MIN_FREE_BYTES = 1400L * 1024L * 1024L;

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

    private static final class Link {
        final String path;
        final String target;
        Link(String path, String target) { this.path = path; this.target = target; }
    }

    private ProtonInstaller() {}

    public static void install(Context context, Callback callback) {
        Context app = context.getApplicationContext();
        Executors.newSingleThreadExecutor().execute(() -> {
            Result result;
            try {
                result = installBlocking(app, callback);
            } catch (Exception e) {
                result = new Result(false, "Proton no se pudo preparar: " + e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()));
            }
            if (callback != null) callback.onComplete(result);
        });
    }

    private static Result installBlocking(Context context, Callback callback) throws Exception {
        File destination = new File(context.getFilesDir(), "installed_components/proton/" + VERSION);
        File marker = new File(destination, ".tew2-proton-verified");
        if (marker.isFile() && new File(destination, "bin/wine").isFile()
                && new File(destination, "lib").isDirectory()
                && new File(destination, "prefixPack.txz").isFile()) {
            return new Result(true, "Proton " + VERSION + " ya está descargado y verificado.");
        }

        StatFs stat = new StatFs(context.getFilesDir().getAbsolutePath());
        if (stat.getAvailableBytes() < MIN_FREE_BYTES) {
            throw new Exception("Se necesitan al menos 1.4 GB libres para preparar Proton.");
        }

        File work = new File(context.getCacheDir(), "proton-" + VERSION);
        deleteRecursively(work);
        if (!work.mkdirs() && !work.isDirectory()) throw new Exception("No se pudo crear el área temporal.");
        File archive = new File(work, "proton.wcp");
        report(callback, "Descargando Proton 11.0-3 ARM64EC…");
        download(archive, callback);

        if (archive.length() != PACKAGE_SIZE) throw new Exception("El tamaño del paquete Proton no coincide.");
        String actualHash = sha256(archive);
        if (!SHA256.equalsIgnoreCase(actualHash)) throw new Exception("SHA-256 de Proton incorrecto; paquete rechazado.");

        report(callback, "Proton verificado. Extrayendo el paquete WCP…");
        File staging = new File(work, "staging");
        if (!staging.mkdirs() && !staging.isDirectory()) throw new Exception("No se pudo crear la carpeta de extracción.");
        extractZstdTar(archive, staging);

        File profileFile = new File(staging, "profile.json");
        if (!profileFile.isFile()) throw new Exception("El WCP no contiene profile.json.");
        JSONObject profile;
        try (InputStream in = new FileInputStream(profileFile)) {
            byte[] bytes = readLimited(in, 128 * 1024);
            profile = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
        }
        if (!"Proton".equalsIgnoreCase(profile.optString("type", ""))) throw new Exception("El perfil no corresponde a Proton.");
        String versionName = profile.optString("versionName", "");
        if (!versionName.contains("11.0-3") || !versionName.toLowerCase(Locale.US).contains("arm64ec")) {
            throw new Exception("La versión o arquitectura declarada en profile.json no coincide.");
        }
        JSONObject config = profile.optJSONObject("proton");
        if (config == null) config = profile.optJSONObject("wine");
        if (config == null) throw new Exception("El perfil no declara las rutas de Wine/Proton.");
        String binPath = config.optString("binPath", "bin");
        String libPath = config.optString("libPath", "lib");
        String prefixPack = config.optString("prefixPack", "prefixPack.txz");
        if (!"bin".equals(binPath) || !"lib".equals(libPath) || !"prefixPack.txz".equals(prefixPack)) {
            throw new Exception("Las rutas internas del paquete no son las esperadas.");
        }
        if (!new File(staging, "bin/wine").isFile() || !new File(staging, "lib").isDirectory()
                || !new File(staging, "prefixPack.txz").isFile()) {
            throw new Exception("Faltan bin/wine, lib/ o prefixPack.txz dentro del paquete.");
        }

        File parent = destination.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) throw new Exception("No se pudo crear el almacén Proton.");
        File old = new File(parent, VERSION + ".old");
        deleteRecursively(old);
        if (destination.exists() && !destination.renameTo(old)) throw new Exception("No se pudo respaldar la versión anterior de Proton.");
        if (!staging.renameTo(destination)) {
            if (old.exists()) old.renameTo(destination);
            throw new Exception("No se pudo activar el paquete extraído.");
        }
        try (FileOutputStream out = new FileOutputStream(new File(destination, ".tew2-proton-verified"))) {
            out.write((VERSION + "\nsha256=" + SHA256 + "\n").getBytes(StandardCharsets.UTF_8));
        }
        deleteRecursively(old);
        deleteRecursively(work);

        return new Result(true, "Proton " + VERSION + " descargado, SHA-256 verificado y extraído. El paquete incluye prefixPack.txz; falta conectarlo al entorno Bionic/Wine antes de poder ejecutar el juego.");
    }

    private static void download(File destination, Callback callback) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(PACKAGE_URL).openConnection();
        connection.setConnectTimeout(25000);
        connection.setReadTimeout(120000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "TEW2-Android-ProtonInstaller");
        try {
            int status = connection.getResponseCode();
            if (status != 200) throw new Exception("Descarga Proton HTTP " + status + ".");
            long total = connection.getContentLengthLong();
            if (total > 0 && total != PACKAGE_SIZE) throw new Exception("El servidor anunció un tamaño inesperado para Proton.");
            long received = 0;
            try (InputStream in = new BufferedInputStream(connection.getInputStream());
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(destination))) {
                byte[] buffer = new byte[64 * 1024];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                    received += n;
                    if (total > 0) report(callback, "Descargando Proton 11.0-3… " + Math.min(100, received * 100L / total) + "%");
                }
            }
        } finally {
            connection.disconnect();
        }
    }

    private static void extractZstdTar(File archive, File destination) throws Exception {
        List<Link> links = new ArrayList<>();
        String root = destination.getCanonicalPath();
        try (InputStream raw = new BufferedInputStream(new FileInputStream(archive));
             InputStream zstd = new ZstdCompressorInputStream(raw);
             TarArchiveInputStream tar = new TarArchiveInputStream(zstd)) {
            TarArchiveEntry entry;
            while ((entry = tar.getNextTarEntry()) != null) {
                if (!tar.canReadEntryData(entry)) throw new Exception("Entrada WCP no compatible.");
                File output = safeEntry(destination, root, entry.getName());
                if (entry.isDirectory()) {
                    if (!output.isDirectory() && !output.mkdirs() && !output.isDirectory()) throw new Exception("No se pudo crear un directorio Proton.");
                } else if (entry.isSymbolicLink()) {
                    validateLink(output, root, entry.getLinkName());
                    links.add(new Link(entry.getName(), entry.getLinkName()));
                } else if (entry.isLink()) {
                    throw new Exception("El WCP contiene un hardlink no admitido; se cancela la extracción.");
                } else if (entry.isFile()) {
                    File p = output.getParentFile();
                    if (!p.isDirectory() && !p.mkdirs() && !p.isDirectory()) throw new Exception("No se pudo crear una carpeta Proton.");
                    try (OutputStream out = new BufferedOutputStream(new FileOutputStream(output))) {
                        byte[] buffer = new byte[64 * 1024];
                        int n;
                        while ((n = tar.read(buffer)) != -1) out.write(buffer, 0, n);
                    }
                    try { Os.chmod(output.getAbsolutePath(), entry.getMode() & 0777); } catch (Exception ignored) {}
                }
            }
        }
        for (Link link : links) {
            File output = safeEntry(destination, root, link.path);
            File p = output.getParentFile();
            if (!p.isDirectory() && !p.mkdirs() && !p.isDirectory()) throw new Exception("No se pudo crear el destino de un enlace Proton.");
            Os.symlink(link.target, output.getAbsolutePath());
        }
    }

    private static File safeEntry(File destination, String root, String name) throws Exception {
        String clean = name == null ? "" : name.replace('\\', '/');
        while (clean.startsWith("./")) clean = clean.substring(2);
        if (clean.startsWith("/") || clean.equals("..") || clean.startsWith("../")) throw new Exception("Ruta insegura en el WCP.");
        Path base = destination.getCanonicalFile().toPath();
        Path resolved = base.resolve(clean).normalize();
        if (!resolved.startsWith(base)) throw new Exception("El WCP intenta salir de su carpeta de instalación.");
        return resolved.toFile();
    }

    private static void validateLink(File link, String root, String target) throws Exception {
        if (target == null || target.isEmpty() || target.startsWith("/")) throw new Exception("Enlace simbólico absoluto no permitido en Proton.");
        Path base = link.getParentFile().getCanonicalFile().toPath();
        Path resolved = base.resolve(target).normalize();
        if (!resolved.startsWith(new File(root).getCanonicalFile().toPath())) throw new Exception("Enlace simbólico fuera del paquete Proton.");
    }

    private static byte[] readLimited(InputStream in, int max) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (out.size() + n > max) throw new Exception("profile.json demasiado grande.");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[64 * 1024];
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

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }
}
