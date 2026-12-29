package app.tew2.android;

import android.content.Context;
import android.os.Build;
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
import java.security.MessageDigest;
import java.util.Locale;

/**
 * Installs the Winlator/CMOD-compatible Proton 11.0-3 ARM64EC archive.
 *
 * This is intentionally separate from ProtonInstaller: the .wcp package used
 * by the Bionic staging path is not the .wcp.xz Wine archive consumed by
 * Winlator's ImageFsInstaller and ProtonPackageManager.
 */
public final class WinlatorProtonInstaller {
    public static final String IDENTIFIER = "proton-11.0-3-arm64ec";
    private static final String DOWNLOAD_URL =
            "https://github.com/GameNative/proton-wine/releases/download/proton-11.0-3-20261221/proton-wine-11.0-3-arm64ec.wcp.xz";
    private static final long EXPECTED_SIZE = 107011560L;
    private static final String EXPECTED_SHA256 =
            "d272b48f69951fae7d7eaca02606216718ac826f7fcf298391b47aa6ee3f1cbc";

    public interface Callback {
        void onProgress(String message);
        void onComplete(Result result);
    }

    public static final class Result {
        public final boolean installed;
        public final String message;
        public final File installDirectory;

        private Result(boolean installed, String message, File installDirectory) {
            this.installed = installed;
            this.message = message;
            this.installDirectory = installDirectory;
        }
    }

    private WinlatorProtonInstaller() {}

    public static void install(Context context, Callback callback) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            File archive = null;
            File staging = null;
            File backup = null;
            try {
                if (Build.VERSION.SDK_INT < 28) {
                    throw new Exception("Este Proton ARM64EC requiere Android 9 (API 28) o posterior.");
                }
                File imageRoot = new File(app.getFilesDir(), "imagefs");
                File marker = new File(new File(imageRoot, ".winlator"), ".img_version");
                File usrBin = new File(imageRoot, "usr/bin");
                File usrLib = new File(imageRoot, "usr/lib");
                if (!imageRoot.isDirectory() || !marker.isFile()
                        || !usrBin.isDirectory() || !usrLib.isDirectory()) {
                    throw new Exception("Primero debe instalarse el ImageFS glibc completo de Winlator.");
                }
                String version = readFirstLine(marker);
                if (!"26".equals(version.trim())) {
                    throw new Exception("El ImageFS no corresponde a Winlator-Ludashi 5.0 (versión 26).");
                }

                File opt = new File(imageRoot, "opt");
                if (!opt.isDirectory() && !opt.mkdirs()) {
                    throw new Exception("No se pudo crear imagefs/opt.");
                }
                File target = new File(opt, IDENTIFIER);
                File wine = new File(target, "bin/wine");
                if (wine.isFile()) {
                    finish(callback, new Result(true, "Proton 11.0-3 ARM64EC ya está instalado en ImageFS.", target));
                    return;
                }

                File cache = new File(app.getCacheDir(), "winlator-runtime");
                if (!cache.isDirectory() && !cache.mkdirs()) {
                    throw new Exception("No se pudo crear la carpeta temporal del runtime.");
                }
                archive = new File(cache, "proton-wine-11.0-3-arm64ec.wcp.xz.part");
                staging = new File(opt, "." + IDENTIFIER + ".staging");
                backup = new File(opt, "." + IDENTIFIER + ".backup");
                deleteTree(staging);
                deleteTree(backup);

                progress(callback, "Descargando Proton 11.0-3 compatible con Winlator…");
                downloadVerified(archive, callback);

                progress(callback, "Verificando y extrayendo el archivo Proton…");
                if (!staging.mkdirs()) throw new Exception("No se pudo crear el directorio temporal de Proton.");
                extractXzTar(archive, staging);

                File stagedWine = new File(staging, "bin/wine");
                if (!stagedWine.isFile()) {
                    throw new Exception("El paquete no contiene bin/wine; se canceló la instalación.");
                }

                if (target.exists() && !target.renameTo(backup)) {
                    throw new Exception("No se pudo guardar la instalación anterior de Proton.");
                }
                if (!staging.renameTo(target)) {
                    if (backup.exists()) backup.renameTo(target);
                    throw new Exception("No se pudo activar Proton 11.0-3 dentro de ImageFS.");
                }
                deleteTree(backup);
                finish(callback, new Result(true,
                        "Proton 11.0-3 ARM64EC instalado en imagefs/opt/" + IDENTIFIER + ".", target));
            } catch (Exception error) {
                deleteTree(staging);
                if (backup != null && backup.exists()) {
                    File imageRoot = new File(app.getFilesDir(), "imagefs");
                    File target = new File(new File(imageRoot, "opt"), IDENTIFIER);
                    if (!target.exists()) backup.renameTo(target);
                }
                finish(callback, new Result(false,
                        "No se pudo instalar Proton Winlator: " + error.getClass().getSimpleName()
                                + ": " + String.valueOf(error.getMessage()), null));
            } finally {
                if (archive != null) archive.delete();
            }
        }, "TEW2-Winlator-Proton-Installer").start();
    }

    private static String readFirstLine(File file) throws Exception {
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(file))) {
            String line = reader.readLine();
            return line == null ? "" : line;
        }
    }

    private static void downloadVerified(File output, Callback callback) throws Exception {
        HttpURLConnection connection = null;
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try {
            connection = (HttpURLConnection) new URL(DOWNLOAD_URL).openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setConnectTimeout(30000);
            connection.setReadTimeout(120000);
            connection.setRequestProperty("User-Agent", "TEW2-Android-Runtime-Installer");
            int response = connection.getResponseCode();
            if (response != HttpURLConnection.HTTP_OK) {
                throw new Exception("HTTP " + response + " al descargar Proton.");
            }
            long declared = connection.getContentLengthLong();
            if (declared > 0 && declared != EXPECTED_SIZE) {
                throw new Exception("El tamaño anunciado del paquete no coincide.");
            }
            long total = 0;
            try (InputStream in = new BufferedInputStream(connection.getInputStream());
                 FileOutputStream raw = new FileOutputStream(output);
                 BufferedOutputStream out = new BufferedOutputStream(raw)) {
                byte[] buffer = new byte[65536];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    total += count;
                    if (total > EXPECTED_SIZE) throw new Exception("El paquete descargado supera el tamaño esperado.");
                    digest.update(buffer, 0, count);
                    out.write(buffer, 0, count);
                    if (callback != null) {
                        callback.onProgress(String.format(Locale.US,
                                "Descargando Proton: %.1f / %.1f MB",
                                total / 1048576d, EXPECTED_SIZE / 1048576d));
                    }
                }
                out.flush();
                raw.getFD().sync();
            }
            if (total != EXPECTED_SIZE) throw new Exception("El tamaño descargado de Proton no coincide.");
            StringBuilder hex = new StringBuilder();
            for (byte value : digest.digest()) hex.append(String.format(Locale.US, "%02x", value & 0xff));
            if (!EXPECTED_SHA256.equals(hex.toString())) {
                throw new Exception("SHA-256 incorrecto; el archivo no se instalará.");
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static void extractXzTar(File archive, File destination) throws Exception {
        String canonicalRoot = destination.getCanonicalPath();
        String prefix = canonicalRoot.endsWith(File.separator) ? canonicalRoot : canonicalRoot + File.separator;
        try (InputStream raw = new BufferedInputStream(new FileInputStream(archive));
             XZCompressorInputStream xz = new XZCompressorInputStream(raw);
             TarArchiveInputStream tar = new TarArchiveInputStream(xz)) {
            TarArchiveEntry entry;
            while ((entry = tar.getNextTarEntry()) != null) {
                if (!tar.canReadEntryData(entry)) continue;
                File output = new File(destination, entry.getName());
                String canonical = output.getCanonicalPath();
                if (!canonical.equals(canonicalRoot) && !canonical.startsWith(prefix)) {
                    throw new Exception("Entrada TAR fuera del destino bloqueada: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    if (!output.isDirectory() && !output.mkdirs()) {
                        throw new Exception("No se pudo crear un directorio de Proton.");
                    }
                } else {
                    File parent = output.getParentFile();
                    if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                        throw new Exception("No se pudo crear una carpeta de Proton.");
                    }
                    if (entry.isSymbolicLink()) {
                        if (output.exists() || java.nio.file.Files.isSymbolicLink(output.toPath())) output.delete();
                        Os.symlink(entry.getLinkName(), output.getAbsolutePath());
                    } else {
                        try (FileOutputStream file = new FileOutputStream(output);
                             BufferedOutputStream out = new BufferedOutputStream(file)) {
                            byte[] buffer = new byte[65536];
                            int count;
                            while ((count = tar.read(buffer)) != -1) out.write(buffer, 0, count);
                            out.flush();
                            file.getFD().sync();
                        }
                        try { Os.chmod(output.getAbsolutePath(), 0771); } catch (Exception ignored) {}
                    }
                }
            }
        }
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory() && !java.nio.file.Files.isSymbolicLink(file.toPath())) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteTree(child);
        }
        file.delete();
    }

    private static void progress(Callback callback, String message) {
        if (callback != null) callback.onProgress(message);
    }

    private static void finish(Callback callback, Result result) {
        if (callback != null) callback.onComplete(result);
    }
}
