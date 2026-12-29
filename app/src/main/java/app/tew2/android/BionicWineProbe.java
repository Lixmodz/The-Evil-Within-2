package app.tew2.android;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Diagnostic-only first-stage Bionic launch check.
 *
 * It invokes the Android system linker with Proton's Wine executable and asks
 * Wine for its version. It does not create a prefix, load FEXCore, install
 * DXVK, or claim that the game can be launched.
 */
public final class BionicWineProbe {
    public static final class Result {
        public final boolean passed;
        public final String message;

        Result(boolean passed, String message) {
            this.passed = passed;
            this.message = message;
        }
    }

    private static final long TIMEOUT_SECONDS = 20;
    private static final int MAX_OUTPUT_BYTES = 48 * 1024;

    private BionicWineProbe() {}

    public static Result run(Context context) {
        Process process = null;
        try {
            File files = context.getFilesDir().getCanonicalFile();
            File image = new File(files, "imagefs_bionic").getCanonicalFile();
            File shared = new File(files, "imagefs_shared/proton").getCanonicalFile();
            if (!new File(image, ".tew2-bionic-imagefs-staged").isFile()
                    || !new File(image, "usr/bin").isDirectory()) {
                return new Result(false, "La ImageFS Bionic no está preparada para probar Wine.");
            }

            File record = new File(shared, ".tew2-proton-installed");
            if (!record.isFile()) return new Result(false, "No se encontró el registro de Proton instalado.");
            String folder = readText(record, 1024).trim();
            if (!folder.matches("[A-Za-z0-9._-]{1,160}")) {
                return new Result(false, "El registro de Proton contiene una ruta no válida.");
            }

            File proton = new File(shared, folder).getCanonicalFile();
            if (!proton.toPath().startsWith(shared.toPath())
                    || !new File(proton, ".tew2-proton-verified").isFile()) {
                return new Result(false, "La instalación Proton no superó la validación de ruta.");
            }

            JSONObject profile = new JSONObject(readText(new File(proton, "profile.json"), 128 * 1024));
            String version = profile.optString("versionName", "");
            if (!"Proton".equalsIgnoreCase(profile.optString("type", ""))
                    || !version.toLowerCase(Locale.ROOT).contains("11.0-3")
                    || !version.toLowerCase(Locale.ROOT).contains("arm64ec")) {
                return new Result(false, "El perfil no es Proton 11.0-3 ARM64EC.");
            }

            JSONObject config = profile.optJSONObject("proton");
            if (config == null) config = profile.optJSONObject("wine");
            if (config == null) return new Result(false, "El perfil Proton no declara la configuración Wine.");
            String binPath = config.optString("binPath", "");
            String libPath = config.optString("libPath", "");
            if (!safeRelative(binPath) || !safeRelative(libPath)) {
                return new Result(false, "Las rutas de Wine declaradas en profile.json no son válidas.");
            }

            File wine = new File(proton, binPath + "/wine").getCanonicalFile();
            File libs = new File(proton, libPath).getCanonicalFile();
            if (!wine.toPath().startsWith(proton.toPath()) || !wine.isFile()
                    || !libs.toPath().startsWith(proton.toPath()) || !libs.isDirectory()) {
                return new Result(false, "No se encontró Wine o su carpeta de bibliotecas.");
            }

            File linker = new File("/system/bin/linker64");
            if (!linker.isFile()) return new Result(false, "Android no expone /system/bin/linker64 en este dispositivo.");

            File home = new File(image, "home/tew2");
            if (!home.isDirectory() && !home.mkdirs() && !home.isDirectory()) {
                return new Result(false, "No se pudo crear HOME dentro de ImageFS Bionic.");
            }
            File temp = new File(context.getCacheDir(), "bionic-wine-probe");
            if (!temp.isDirectory() && !temp.mkdirs() && !temp.isDirectory()) {
                return new Result(false, "No se pudo crear el directorio temporal de diagnóstico.");
            }

            String libraryPath = libs.getAbsolutePath()
                    + ":" + new File(image, "usr/lib").getCanonicalPath()
                    + ":" + new File(image, "usr/lib64").getCanonicalPath();

            ProcessBuilder builder = new ProcessBuilder(
                    linker.getAbsolutePath(), wine.getAbsolutePath(), "--version");
            builder.redirectErrorStream(true);
            java.util.Map<String, String> env = builder.environment();
            env.put("HOME", home.getAbsolutePath());
            env.put("TMPDIR", temp.getAbsolutePath());
            env.put("PATH", new File(image, "usr/bin").getAbsolutePath()
                    + ":" + new File(proton, binPath).getAbsolutePath()
                    + ":/system/bin");
            env.put("LD_LIBRARY_PATH", libraryPath);
            env.put("TEW2_BIONIC_PROBE", "1");

            process = builder.start();
            final Process captured = process;
            final ByteArrayOutputStream output = new ByteArrayOutputStream();
            Thread reader = new Thread(() -> copyLimited(captured, output), "tew2-wine-probe-output");
            reader.setDaemon(true);
            reader.start();

            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroy();
                if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly();
                return new Result(false, "Wine no respondió a --version en 20 segundos. Salida: " + outputText(output));
            }
            reader.join(1500);
            int exit = process.exitValue();
            String text = outputText(output);
            if (exit == 0 && !text.trim().isEmpty()) {
                return new Result(true, "El linker64 pudo iniciar Wine ARM64EC y Wine respondió a --version. " + text);
            }
            return new Result(false, "La prueba de inicio de Wine falló (código " + exit + "). " + text);
        } catch (Exception e) {
            if (process != null) process.destroyForcibly();
            return new Result(false, "No se pudo ejecutar la prueba Bionic/Wine: "
                    + e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()));
        }
    }

    private static boolean safeRelative(String value) {
        return value != null && !value.isEmpty() && !value.startsWith("/")
                && !value.contains("..") && value.indexOf('\\') < 0
                && value.matches("[A-Za-z0-9._/-]{1,240}");
    }

    private static String readText(File file, int limit) throws Exception {
        if (!file.isFile()) throw new Exception("No existe " + file.getName() + ".");
        try (InputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > limit) throw new Exception("Metadatos demasiado grandes.");
                out.write(buffer, 0, count);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void copyLimited(Process process, ByteArrayOutputStream output) {
        try (InputStream in = process.getInputStream()) {
            byte[] buffer = new byte[2048];
            int count;
            while ((count = in.read(buffer)) != -1) {
                synchronized (output) {
                    int remaining = MAX_OUTPUT_BYTES - output.size();
                    if (remaining <= 0) break;
                    output.write(buffer, 0, Math.min(count, remaining));
                }
            }
        } catch (Exception ignored) { }
    }

    private static String outputText(ByteArrayOutputStream output) {
        synchronized (output) {
            String value = new String(output.toByteArray(), StandardCharsets.UTF_8).trim();
            return value.length() > 4000 ? value.substring(0, 4000) : value;
        }
    }
}
