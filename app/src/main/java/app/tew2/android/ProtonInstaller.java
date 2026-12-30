package app.tew2.android;

import android.content.Context;
import android.os.StatFs;
import android.system.Os;
import android.system.OsConstants;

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
    private static final String VERSION = "11.0-7-arm64ec";
    private static final String PACKAGE_URL = "https://github.com/The412Banner/winlator-contents/releases/download/bionic-layers-20260911-xp/GE-proton-11.0-7-arm64ec.wcp";
    private static final String SHA256 = "3c4d2c1f1473570b84f186c17fc1fc8cfb47b9d285ba5b004ee981e09f1b008c";
    private static final long PACKAGE_SIZE = 94590448L;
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
        File sharedProton = new File(context.getFilesDir(), "imagefs_shared/proton");
        if (!sharedProton.isDirectory() && !sharedProton.mkdirs() && !sharedProton.isDirectory()) {
            throw new Exception("No se pudo crear imagefs_shared/proton.");
        }
        File installedRecord = new File(sharedProton, ".tew2-proton-installed");
        if (installedRecord.isFile()) {
            try (InputStream in = new FileInputStream(installedRecord)) {
                String folder = new String(readLimited(in, 1024), StandardCharsets.UTF_8).trim();
                File existing = new File(sharedProton, folder);
                File marker = new File(existing, ".tew2-proton-verified");
                if (folder.matches("[A-Za-z0-9._-]{1,160}") && marker.isFile()
                        && new File(existing, "profile.json").isFile()) {
                    return new Result(true, "Proton " + VERSION + " ya está instalado en imagefs_shared/proton.");
                }
            } catch (Exception ignored) { }
        }

        StatFs stat = new StatFs(context.getFilesDir().getAbsolutePath());
        if (stat.getAvailableBytes() < MIN_FREE_BYTES) {
            throw new Exception("Se necesitan al menos 1.4 GB libres para preparar Proton.");
        }

        File work = new File(context.getCacheDir(), "proton-" + VERSION);
        deleteRecursively(work);
        if (!work.mkdirs() && !work.isDirectory()) throw new Exception("No se pudo crear el área temporal.");
        File archive = new File(work, "proton.wcp");
        report(callback, "Descargando Proton 11.0-7 ARM64EC…");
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
        int versionCode = profile.optInt("versionCode", -1);
        if (!versionName.toLowerCase(Locale.US).contains("11.0-7") || !versionName.toLowerCase(Locale.US).contains("arm64ec")
                || versionCode < 0) {
            throw new Exception("La versión, arquitectura o código declarados en profile.json no coinciden.");
        }
        if (!versionName.toLowerCase(Locale.US).startsWith("proton")) versionName = "proton-" + versionName;
        JSONObject config = profile.optJSONObject("proton");
        if (config == null) config = profile.optJSONObject("wine");
        if (config == null) throw new Exception("El perfil no declara las rutas de Wine/Proton.");
        String binPath = config.optString("binPath", "");
        String libPath = config.optString("libPath", "");
        String prefixPack = config.optString("prefixPack", "");
        if (!safeRelativePath(binPath) || !safeRelativePath(libPath) || !safeRelativePath(prefixPack)) {
            throw new Exception("Las rutas declaradas por profile.json no son válidas.");
        }
        if (!new File(staging, binPath + "/wine").isFile() || !new File(staging, libPath).isDirectory()
                || !new File(staging, prefixPack).isFile()) {
            throw new Exception("Faltan los archivos indicados por profile.json (Wine, bibliotecas o prefix pack).");
        }
        // This package is staged for the isolated Bionic runtime. It is not
        // registered through Winlator ContentsManager, so profile.files is
        // neither required nor consumed by BionicProtonLinker/PrefixInstaller.

        File parent = sharedProton;
        String installFolder = versionName + "-" + versionCode;
        if (!installFolder.matches("[A-Za-z0-9._-]{1,160}")) throw new Exception("Nombre de instalación Proton no válido.");
        File destination = new File(parent, installFolder);
        File old = new File(parent, installFolder + ".old");
        deleteRecursively(old);
        if (destination.exists() && !destination.renameTo(old)) throw new Exception("No se pudo respaldar la versión anterior de Proton.");
        if (!staging.renameTo(destination)) {
            if (old.exists()) old.renameTo(destination);
            throw new Exception("No se pudo activar el paquete extraído.");
        }
        try (FileOutputStream out = new FileOutputStream(new File(destination, ".tew2-proton-verified"))) {
            out.write((VERSION + "\nsha256=" + SHA256 + "\n").getBytes(StandardCharsets.UTF_8));
        }
        try (FileOutputStream out = new FileOutputStream(installedRecord)) {
            out.write(installFolder.getBytes(StandardCharsets.UTF_8));
        }
        deleteRecursively(old);
        deleteRecursively(work);

        return new Result(true, "Proton " + VERSION + " descargado, verificado y guardado en imagefs_shared/proton/" + installFolder + ". El prefijo aún debe inicializarse dentro de Bionic.");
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
                    if (total > 0) report(callback, "Descargando Proton 11.0-7… " + Math.min(100, received * 100L / total) + "%");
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
            ensureSafeLinkParent(destination, p);
            if (output.exists()) throw new Exception("La ruta de un enlace Proton ya existe.");
            Os.symlink(link.target, output.getAbsolutePath());
        }
    }

    /**
     * Symlinks are created only after regular files, and their parent chain
     * must remain real directories. This prevents an earlier archive link
     * from redirecting a later link creation outside the extraction root.
     */
    private static void ensureSafeLinkParent(File destination, File parent) throws Exception {
        String root = destination.getCanonicalPath();
        String target = parent.getCanonicalPath();
        if (!target.equals(root) && !target.startsWith(root + File.separator)) {
            throw new Exception("El directorio padre del enlace Proton sale de la raíz.");
        }
        String relative = target.equals(root) ? "" : target.substring(root.length() + 1);
        File current = destination;
        if (!relative.isEmpty()) {
            for (String segment : relative.split("/")) {
                current = new File(current, segment);
                android.system.StructStat stat = Os.lstat(current.getAbsolutePath());
                if (!OsConstants.S_ISDIR(stat.st_mode) || OsConstants.S_ISLNK(stat.st_mode)) {
                    throw new Exception("El enlace Proton tiene un directorio padre no válido.");
                }
            }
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

    private static boolean safeRelativePath(String value) {
        if (value == null || value.isEmpty() || value.startsWith("/") || value.contains("..") || value.indexOf('\\') >= 0) return false;
        return value.matches("[A-Za-z0-9._/-]{1,240}");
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
