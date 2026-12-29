package app.tew2.android;

import android.content.Context;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONObject;

public final class DriverPackageInstaller {
    private static final String URL_V32 = "https://github.com/whitebelyash/AdrenoToolsDrivers/releases/download/tu_v32/mainline-turnip-V32.zip";
    private static final String SHA256_V32 = "a40b086926916e3960c832fce3014c26ec946b956c46681a726d927e2700ad10";
    private DriverPackageInstaller() {}

    public interface Callback {
        void onProgress(String message);
        void onComplete(boolean success, String message);
    }

    public static void installTurnipV32(Context context, Callback callback) {
        new Thread(() -> {
            boolean ok = false;
            String message;
            try {
                File base = new File(context.getFilesDir(), "contents/adrenotools");
                File work = new File(context.getCacheDir(), "turnip-v32-install");
                deleteTree(work);
                if (!work.mkdirs() && !work.isDirectory()) throw new IOException("No se pudo crear el área temporal.");
                File zip = new File(work, "turnip-v32.zip");
                report(callback, "Descargando Turnip V32…");
                download(zip, callback);
                if (!SHA256_V32.equalsIgnoreCase(sha256(zip))) throw new IOException("SHA-256 no coincide; paquete rechazado.");
                report(callback, "Verificando el paquete Turnip…");
                File staging = new File(work, "driver");
                if (!staging.mkdirs() && !staging.isDirectory()) throw new IOException("No se pudo crear la carpeta del driver.");
                extractSafe(zip, staging);
                File meta = new File(staging, "meta.json");
                if (!meta.isFile()) throw new IOException("El ZIP no contiene meta.json; no es un paquete AdrenoTools válido.");
                JSONObject json;
                try (FileInputStream in = new FileInputStream(meta)) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] b = new byte[4096]; int n;
                    while ((n = in.read(b)) != -1) {
                        if (out.size() + n > 65536) throw new IOException("meta.json demasiado grande.");
                        out.write(b, 0, n);
                    }
                    json = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
                }
                String library = json.optString("libraryName", "");
                String name = json.optString("name", "");
                if (library.isEmpty() || name.isEmpty()) throw new IOException("meta.json no declara name y libraryName.");
                File lib = findFile(staging, library);
                if (lib == null || lib.length() < 1024) throw new IOException("No se encontró la biblioteca declarada por meta.json: " + library);
                if (!base.isDirectory() && !base.mkdirs() && !base.isDirectory()) throw new IOException("No se pudo crear el almacén de drivers.");
                File destination = new File(base, "turnip-v32");
                deleteTree(destination);
                if (!staging.renameTo(destination)) throw new IOException("No se pudo guardar el driver validado.");
                ok = true;
                message = "Turnip V32 descargado y validado (" + name + "). Aún no está activo: falta conectar AdrenoTools al cargador Vulkan del runtime.";
                deleteTree(work);
            } catch (Exception e) {
                message = "No se pudo instalar Turnip V32: " + e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage());
            }
            final boolean success = ok;
            final String result = message;
            if (callback != null) callback.onComplete(success, result);
        }).start();
    }

    private static void download(File file, Callback callback) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(URL_V32).openConnection();
        c.setConnectTimeout(20000); c.setReadTimeout(90000); c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "TEW2-Android-DriverInstaller");
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            long total = c.getContentLengthLong(), done = 0;
            try (InputStream in = new BufferedInputStream(c.getInputStream());
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(file))) {
                byte[] b = new byte[32768]; int n;
                while ((n = in.read(b)) != -1) {
                    out.write(b, 0, n); done += n;
                    if (total > 0 && callback != null) report(callback, "Descargando Turnip V32… " + Math.min(100, done * 100 / total) + "%");
                }
            }
        } finally { c.disconnect(); }
    }

    private static void extractSafe(File zip, File destination) throws Exception {
        String root = destination.getCanonicalPath() + File.separator;
        try (ZipInputStream in = new ZipInputStream(new BufferedInputStream(new FileInputStream(zip)))) {
            ZipEntry entry;
            byte[] b = new byte[32768];
            while ((entry = in.getNextEntry()) != null) {
                File out = new File(destination, entry.getName());
                String path = out.getCanonicalPath();
                if (!path.startsWith(root) && !path.equals(destination.getCanonicalPath())) throw new IOException("Ruta insegura dentro del ZIP.");
                if (entry.isDirectory()) {
                    if (!out.mkdirs() && !out.isDirectory()) throw new IOException("No se pudo crear carpeta del driver.");
                } else {
                    File parent = out.getParentFile();
                    if (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) throw new IOException("No se pudo crear carpeta del driver.");
                    try (OutputStream stream = new BufferedOutputStream(new FileOutputStream(out))) {
                        int n; while ((n = in.read(b)) != -1) stream.write(b, 0, n);
                    }
                }
                in.closeEntry();
            }
        }
    }

    private static File findFile(File root, String name) {
        File direct = new File(root, name);
        if (direct.isFile()) return direct;
        File[] children = root.listFiles();
        if (children != null) for (File child : children) {
            if (child.isDirectory()) { File found = findFile(child, name); if (found != null) return found; }
            else if (child.getName().equals(name)) return child;
        }
        return null;
    }

    private static String sha256(File file) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            byte[] b = new byte[32768]; int n; while ((n = in.read(b)) != -1) d.update(b, 0, n);
        }
        StringBuilder s = new StringBuilder();
        for (byte b : d.digest()) s.append(String.format(Locale.US, "%02x", b & 255));
        return s.toString();
    }

    private static void report(Callback c, String value) { if (c != null) c.onProgress(value); }
    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) { File[] list = f.listFiles(); if (list != null) for (File x : list) deleteTree(x); }
        f.delete();
    }
}
