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
                File etc = new File(imageRoot, "etc");
                boolean completeImageFs = marker.isFile()
                        && "26".equals(readFirstLine(marker).trim());
                boolean recognizedBaseStage = isRecognizedBaseStage(imageRoot);
                if (!imageRoot.isDirectory() || !usrBin.isDirectory()
                        || !usrLib.isDirectory() || !etc.isDirectory()
                        || (!completeImageFs && !recognizedBaseStage)) {
                    throw new Exception("Se requiere el ImageFS glibc completo o la base Winlator 5.0 verificada; no se instalará Proton en una ruta no reconocida.");
                }

                File canonicalImageRoot = imageRoot.getCanonicalFile();
                File opt = new File(canonicalImageRoot, "opt").getCanonicalFile();
                if (!opt.toPath().startsWith(canonicalImageRoot.toPath()) || opt.equals(canonicalImageRoot)) {
                    throw new Exception("La carpeta imagefs/opt sale de la raíz privada de ImageFS.");
                }
                if (!opt.isDirectory() && !opt.mkdirs()) {
                    throw new Exception("No se pudo crear imagefs/opt.");
                }
                File target = new File(opt, IDENTIFIER).getCanonicalFile();
                File wine = new File(target, "bin/wine");
                if (wine.isFile()) {
                    WinlatorProtonProfile.Result existingProfile =
                            WinlatorProtonProfile.inspect(canonicalImageRoot);
                    if (existingProfile.valid) {
                        finish(callback, new Result(true,
                                "Proton 11.0-3 ARM64EC y sus DLL comunes ya están verificados en ImageFS.", target));
                        return;
                    }
                    backup = new File(opt, "." + IDENTIFIER + ".invalid-backup");
                    deleteTree(backup);
                    if (!target.renameTo(backup)) {
                        throw new Exception("El perfil Proton existente está incompleto y no se pudo apartar para repararlo: "
                                + existingProfile.message);
                    }
                }

                File cache = new File(app.getCacheDir(), "winlator-runtime");
                if (!cache.isDirectory() && !cache.mkdirs()) {
                    throw new Exception("No se pudo crear la carpeta temporal del runtime.");
                }
                archive = new File(cache, "proton-wine-11.0-3-arm64ec.wcp.xz.part");
                staging = new File(opt, "." + IDENTIFIER + ".staging");
                if (backup == null) backup = new File(opt, "." + IDENTIFIER + ".backup");
                deleteTree(staging);
                if (backup.exists() && !target.exists()) {
                    // Keep an invalid prior profile staged until the replacement passes validation.
                } else {
                    deleteTree(backup);
                }

                progress(callback, "Descargando Proton 11.0-3 compatible con Winlator…");
                downloadVerified(archive, callback);

                progress(callback, "Verificando y extrayendo el archivo Proton…");
                if (!staging.mkdirs()) throw new Exception("No se pudo crear el directorio temporal de Proton.");
                extractXzTar(archive, staging);

                File stagedWine = new File(staging, "bin/wine");
                if (!stagedWine.isFile()) {
                    throw new Exception("El paquete no contiene bin/wine; se canceló la instalación.");
                }
                File stagedPrefixPack = new File(staging, "prefixPack.txz");
                if (!stagedPrefixPack.isFile() || stagedPrefixPack.length() <= 0) {
                    throw new Exception("El paquete no contiene prefixPack.txz; ContainerManager no podrá crear el contenedor.");
                }

                if (target.exists() && !target.renameTo(backup)) {
                    throw new Exception("No se pudo guardar la instalación anterior de Proton.");
                }
                if (!staging.renameTo(target)) {
                    if (backup.exists()) backup.renameTo(target);
                    throw new Exception("No se pudo activar Proton 11.0-3 dentro de ImageFS.");
                }
                WinlatorProtonProfile.Result installedProfile =
                        WinlatorProtonProfile.inspect(canonicalImageRoot);
                if (!installedProfile.valid) {
                    deleteTree(target);
                    if (backup.exists()) backup.renameTo(target);
                    throw new Exception("El paquete Proton no cumple el contrato de ContainerManager: "
                            + installedProfile.message);
                }
                deleteTree(backup);
                finish(callback, new Result(true,
                        "Proton 11.0-3 ARM64EC, prefixPack y DLL comunes verificados en ImageFS.", target));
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

    private static boolean isRecognizedBaseStage(File imageRoot) {
        File marker = new File(imageRoot, ".tew2-winlator-imagefs-base-staged");
        if (!marker.isFile() || java.nio.file.Files.isSymbolicLink(marker.toPath())) return false;
        try (java.io.BufferedReader reader =
                     new java.io.BufferedReader(new java.io.FileReader(marker))) {
            return "source=Winlator-Ludashi 5.0".equals(reader.readLine())
                    && "archive_sha256=6d2ef38912d3818d8d6deb7ced2fcd69fcd6618012e526ee6b770f313e9c40b5".equals(reader.readLine())
                    && reader.readLine() == null;
        } catch (Exception invalidMarker) {
            return false;
        }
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
        java.nio.file.Path root = destination.toPath().toAbsolutePath().normalize();
        java.util.List<String[]> symlinks = new java.util.ArrayList<>();
        // Extract regular files and directories first. Creating symlinks during
        // this pass would let a later TAR entry write through a link outside staging.
        try (InputStream raw = new BufferedInputStream(new FileInputStream(archive));
             XZCompressorInputStream xz = new XZCompressorInputStream(raw);
             TarArchiveInputStream tar = new TarArchiveInputStream(xz)) {
            TarArchiveEntry entry;
            while ((entry = tar.getNextTarEntry()) != null) {
                if (!tar.canReadEntryData(entry)) {
                    if (entry.isLink()) throw new Exception("No se permiten hard links en el paquete Proton.");
                    continue;
                }
                java.nio.file.Path relative = java.nio.file.Paths.get(entry.getName()).normalize();
                if (relative.isAbsolute() || relative.getNameCount() == 0
                        || relative.startsWith("..")) {
                    throw new Exception("Ruta TAR inválida bloqueada: " + entry.getName());
                }
                java.nio.file.Path target = root.resolve(relative).normalize();
                if (!target.startsWith(root) || target.equals(root)) {
                    throw new Exception("Entrada TAR fuera del destino bloqueada: " + entry.getName());
                }
                File output = target.toFile();
                if (entry.isSymbolicLink()) {
                    java.nio.file.Path linkTarget = java.nio.file.Paths.get(entry.getLinkName());
                    if (linkTarget.isAbsolute()
                            || !target.getParent().resolve(linkTarget).normalize().startsWith(root)) {
                        throw new Exception("Enlace simbólico TAR fuera del destino bloqueado: " + entry.getName());
                    }
                    symlinks.add(new String[]{relative.toString(), entry.getLinkName()});
                    continue;
                }
                if (entry.isLink() || (!entry.isDirectory() && !entry.isFile())) {
                    throw new Exception("Tipo de entrada TAR no permitido: " + entry.getName());
                }
                File parent = output.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                    throw new Exception("No se pudo crear una carpeta de Proton.");
                }
                if (entry.isDirectory()) {
                    if (!output.isDirectory() && !output.mkdirs()) {
                        throw new Exception("No se pudo crear un directorio de Proton.");
                    }
                } else {
                    if (java.nio.file.Files.isSymbolicLink(output.toPath())) {
                        throw new Exception("Se detectó un enlace inesperado dentro del staging.");
                    }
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

        // Materialize symlinks only after all regular data has been written,
        // so no subsequent archive entry can traverse them during extraction.
        for (String[] link : symlinks) {
            java.nio.file.Path relative = java.nio.file.Paths.get(link[0]).normalize();
            java.nio.file.Path output = root.resolve(relative).normalize();
            java.nio.file.Path linkTarget = java.nio.file.Paths.get(link[1]);
            java.nio.file.Path resolved = output.getParent().resolve(linkTarget).normalize();
            if (linkTarget.isAbsolute() || !output.startsWith(root) || !resolved.startsWith(root)) {
                throw new Exception("Enlace simbólico TAR fuera del destino bloqueado: " + link[0]);
            }
            File parent = output.getParent().toFile();
            if (!parent.isDirectory() || java.nio.file.Files.isSymbolicLink(parent.toPath())) {
                throw new Exception("Directorio padre inválido para enlace Proton: " + link[0]);
            }
            if (java.nio.file.Files.exists(output, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                throw new Exception("Colisión de ruta al crear enlace Proton: " + link[0]);
            }
            Os.symlink(link[1], output.toString());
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
