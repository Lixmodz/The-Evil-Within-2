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
import java.util.concurrent.TimeUnit;

public final class RuntimeBootstrap {
    private static final String SOURCE_COMMIT = "fb615e0bc200ea755fcefd64bf714faaaedf71fe";
    private static final String BASE_URL = "https://raw.githubusercontent.com/brunodev85/winlator-app/" + SOURCE_COMMIT + "/app/src/main/assets/";
    private static final String ROOTFS_SHA1 = "3276da2f280707ccfded5dd76181e7bf7a53ec6e";
    private static final String BOX64_SHA1 = "c505bc89a765f1e259491730f3064772bfb5e00f";
    private static final String ROOTFS_PATCHES_SHA1 = "4eb993b54f2589a4fdba748cc5476eb5e3abeb9e";
    private static final String PULSEAUDIO_SHA1 = "12df2f70b8b6fce7b47813e46075f32e7dc85c70";
    private static final long MIN_FREE_BYTES = 800L * 1024L * 1024L;

    public interface Listener {
        void onProgress(String message);
        void onComplete(Result result);
    }

    public static final class Result {
        public final boolean installed;
        public final boolean box64LaunchTest;
        public final String message;

        Result(boolean installed, boolean box64LaunchTest, String message) {
            this.installed = installed;
            this.box64LaunchTest = box64LaunchTest;
            this.message = message;
        }
    }

    private static final class LinkEntry {
        final String name;
        final String target;
        final boolean symbolic;
        LinkEntry(String name, String target, boolean symbolic) {
            this.name = name;
            this.target = target;
            this.symbolic = symbolic;
        }
    }

    private RuntimeBootstrap() {}

    public static void install(Context context, Listener listener) {
        Context app = context.getApplicationContext();
        Executors.newSingleThreadExecutor().execute(() -> {
            Result result;
            try {
                result = installBlocking(app, listener);
            } catch (Exception error) {
                result = new Result(false, false, "No se pudo instalar el runtime: " + error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage()));
            }
            if (listener != null) listener.onComplete(result);
        });
    }

    private static Result installBlocking(Context context, Listener listener) throws Exception {
        File rootfs = new File(context.getFilesDir(), "rootfs");
        File box64 = new File(rootfs, "usr/local/bin/box64");
        File runtimeMarker = new File(rootfs, ".tew2-runtime-version");
        String installedMarker = "";
        if (runtimeMarker.isFile()) {
            try (InputStream markerInput = new FileInputStream(runtimeMarker)) {
                byte[] markerBytes = new byte[(int) Math.min(runtimeMarker.length(), 4096)];
                int markerLength = markerInput.read(markerBytes);
                if (markerLength > 0) installedMarker = new String(markerBytes, 0, markerLength, StandardCharsets.UTF_8);
            } catch (Exception ignored) { }
        }
        boolean completeBase = installedMarker.contains("rootfs-patches-pinned")
                && installedMarker.contains("pulseaudio-pinned");
        if (new File(rootfs, "usr/bin/env").isFile() && box64.isFile() && completeBase) {
            boolean test = testBox64(box64, rootfs);
            return new Result(true, test, test
                    ? "Runtime base completo encontrado. RootFS, parches, audio y Box64 están instalados."
                    : "Runtime base encontrado, pero Box64 no superó la prueba de ejecución.");
        }

        StatFs storage = new StatFs(context.getFilesDir().getAbsolutePath());
        if (storage.getAvailableBytes() < MIN_FREE_BYTES) {
            return new Result(false, false, "Espacio insuficiente. Se necesitan al menos 800 MB libres para instalar y preparar el runtime base.");
        }

        File work = new File(context.getFilesDir(), "runtime-setup");
        File downloads = new File(work, "downloads");
        File staging = new File(work, "rootfs-staging");
        deleteRecursively(work);
        if (!downloads.mkdirs() && !downloads.isDirectory()) throw new Exception("No se pudo crear el directorio de instalación.");
        if (!staging.mkdirs() && !staging.isDirectory()) throw new Exception("No se pudo crear el directorio temporal.");

        File rootArchive = new File(downloads, "rootfs.tzst");
        File patchesArchive = new File(downloads, "rootfs_patches.tzst");
        File pulseArchive = new File(downloads, "pulseaudio.tzst");
        File boxArchive = new File(downloads, "box64-0.4.4.tzst");

        report(listener, "Descargando sistema base de Winlator…");
        downloadVerified("rootfs.tzst", rootArchive, ROOTFS_SHA1, listener);
        report(listener, "Verificando y preparando archivos del sistema…");
        extractZstdTar(rootArchive, staging);

        report(listener, "Descargando parches oficiales del RootFS…");
        downloadVerified("rootfs_patches.tzst", patchesArchive, ROOTFS_PATCHES_SHA1, listener);
        report(listener, "Aplicando parches del entorno…");
        extractZstdTar(patchesArchive, staging);

        report(listener, "Descargando componentes de audio…");
        downloadVerified("pulseaudio.tzst", pulseArchive, PULSEAUDIO_SHA1, listener);
        report(listener, "Instalando componentes de audio…");
        extractZstdTar(pulseArchive, staging);

        report(listener, "Descargando Box64 ARM64…");
        downloadVerified("box64/box64-0.4.4.tzst", boxArchive, BOX64_SHA1, listener);
        report(listener, "Instalando Box64 en el entorno…");
        extractZstdTar(boxArchive, staging);

        File stagedBox64 = new File(staging, "usr/local/bin/box64");
        File stagedEnv = new File(staging, "usr/bin/env");
        if (!stagedBox64.isFile() || !stagedEnv.isFile()) {
            deleteRecursively(work);
            return new Result(false, false, "Los archivos descargados no contienen la estructura esperada de RootFS y Box64.");
        }

        try { Os.chmod(stagedBox64.getAbsolutePath(), 0755); } catch (Exception ignored) {}
        File marker = new File(staging, ".tew2-runtime-version");
        try (FileOutputStream out = new FileOutputStream(marker)) {
            out.write("rootfs-winlator-pinned\nrootfs-patches-pinned\npulseaudio-pinned\nbox64-0.4.4\n".getBytes(StandardCharsets.UTF_8));
        }

        File backup = new File(context.getFilesDir(), "rootfs-backup");
        deleteRecursively(backup);
        if (rootfs.exists() && !rootfs.renameTo(backup)) {
            deleteRecursively(work);
            throw new Exception("No se pudo respaldar el entorno anterior.");
        }
        if (!staging.renameTo(rootfs)) {
            if (backup.exists()) backup.renameTo(rootfs);
            deleteRecursively(work);
            throw new Exception("No se pudo activar el nuevo RootFS.");
        }
        deleteRecursively(backup);
        deleteRecursively(work);

        boolean launchTest = testBox64(box64, rootfs);
        return new Result(true, launchTest, launchTest
                ? "Sistema base instalado y prueba Box64 --version superada."
                : "Sistema base instalado. Box64 está presente, pero su prueba de ejecución falló; todavía no se puede iniciar Wine ni el juego.");
    }

    private static void downloadVerified(String relativePath, File destination, String expectedGitSha, Listener listener) throws Exception {
        String url = BASE_URL + relativePath;
        File temp = new File(destination.getParentFile(), destination.getName() + ".part");
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(60000);
        connection.setRequestProperty("User-Agent", "TEW2-Android-RuntimeBootstrap");
        connection.connect();
        int status = connection.getResponseCode();
        if (status != 200) {
            connection.disconnect();
            throw new Exception("Descarga HTTP " + status + " para " + destination.getName());
        }
        long expectedLength = connection.getContentLengthLong();
        long received = 0;
        try (InputStream in = new BufferedInputStream(connection.getInputStream());
             OutputStream out = new BufferedOutputStream(new FileOutputStream(temp))) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = in.read(buffer)) != -1) {
                out.write(buffer, 0, count);
                received += count;
                if (expectedLength > 0 && listener != null) {
                    int percent = (int) Math.min(100, (received * 100L) / expectedLength);
                    listener.onProgress("Descargando " + destination.getName() + "… " + percent + "%");
                }
            }
        } finally {
            connection.disconnect();
        }
        String actual = gitBlobSha1(temp);
        if (!expectedGitSha.equalsIgnoreCase(actual)) {
            temp.delete();
            throw new Exception("La verificación SHA-1 de " + destination.getName() + " no coincide.");
        }
        if (destination.exists()) destination.delete();
        if (!temp.renameTo(destination)) throw new Exception("No se pudo guardar " + destination.getName());
    }

    private static String gitBlobSha1(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        long length = file.length();
        digest.update(("blob " + length + "\0").getBytes(StandardCharsets.US_ASCII));
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = in.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        StringBuilder value = new StringBuilder();
        for (byte b : digest.digest()) value.append(String.format(Locale.US, "%02x", b & 0xff));
        return value.toString();
    }

    private static void extractZstdTar(File archive, File destination) throws Exception {
        List<LinkEntry> links = new ArrayList<>();
        List<File> directories = new ArrayList<>();
        String root = destination.getCanonicalPath();
        try (InputStream raw = new BufferedInputStream(new FileInputStream(archive));
             InputStream zstd = new ZstdCompressorInputStream(raw);
             TarArchiveInputStream tar = new TarArchiveInputStream(zstd)) {
            TarArchiveEntry entry;
            while ((entry = tar.getNextTarEntry()) != null) {
                if (!tar.canReadEntryData(entry)) continue;
                File output = safeEntry(destination, root, entry.getName());
                if (entry.isDirectory()) {
                    if (!output.isDirectory() && !output.mkdirs() && !output.isDirectory()) throw new Exception("No se pudo crear un directorio del RootFS.");
                    directories.add(output);
                } else if (entry.isSymbolicLink()) {
                    links.add(new LinkEntry(entry.getName(), entry.getLinkName(), true));
                } else if (entry.isLink()) {
                    links.add(new LinkEntry(entry.getName(), entry.getLinkName(), false));
                } else if (entry.isFile()) {
                    File parent = output.getParentFile();
                    if (parent != null && !parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) throw new Exception("No se pudo crear una carpeta del RootFS.");
                    try (OutputStream out = new BufferedOutputStream(new FileOutputStream(output))) {
                        byte[] buffer = new byte[64 * 1024];
                        int count;
                        while ((count = tar.read(buffer)) != -1) out.write(buffer, 0, count);
                    }
                    try { Os.chmod(output.getAbsolutePath(), entry.getMode() & 0777); } catch (Exception ignored) {}
                }
            }
        }

        for (LinkEntry link : links) {
            File output = safeEntry(destination, root, link.name);
            File parent = output.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            if (link.symbolic) {
                try { Os.symlink(link.target, output.getAbsolutePath()); } catch (Exception ignored) {}
            } else {
                File target = safeEntry(destination, root, link.target);
                if (target.exists()) {
                    try { Os.link(target.getAbsolutePath(), output.getAbsolutePath()); } catch (Exception ignored) {}
                }
            }
        }

        for (int i = directories.size() - 1; i >= 0; i--) {
            File dir = directories.get(i);
            try { Os.chmod(dir.getAbsolutePath(), 0755); } catch (Exception ignored) {}
        }
    }

    private static File safeEntry(File destination, String root, String name) throws Exception {
        String clean = name == null ? "" : name.replace('\\', '/');
        while (clean.startsWith("./")) clean = clean.substring(2);
        if (clean.startsWith("/") || clean.equals("..") || clean.startsWith("../")) throw new Exception("Ruta no válida dentro del archivo runtime.");
        Path base = destination.getCanonicalFile().toPath();
        Path resolved = base.resolve(clean).normalize();
        if (!resolved.startsWith(base)) throw new Exception("El archivo runtime contiene una ruta fuera del destino.");
        return resolved.toFile();
    }

    private static boolean testBox64(File executable, File rootfs) {
        File log = new File(rootfs, ".tew2-box64-test.log");
        try {
            ProcessBuilder builder = new ProcessBuilder(executable.getAbsolutePath(), "--version");
            builder.directory(rootfs);
            builder.redirectErrorStream(true);
            builder.redirectOutput(log);
            java.lang.Process process = builder.start();
            boolean finished = process.waitFor(15, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return false;
            }
            String output = "";
            if (log.isFile()) {
                byte[] bytes = new byte[(int) Math.min(log.length(), 4096)];
                try (FileInputStream in = new FileInputStream(log)) {
                    int n = in.read(bytes);
                    if (n > 0) output = new String(bytes, 0, n, StandardCharsets.UTF_8);
                }
            }
            log.delete();
            return process.exitValue() == 0 && output.toLowerCase(Locale.US).contains("box64");
        } catch (Exception error) {
            log.delete();
            return false;
        }
    }

    private static void report(Listener listener, String message) {
        if (listener != null) listener.onProgress(message);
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
