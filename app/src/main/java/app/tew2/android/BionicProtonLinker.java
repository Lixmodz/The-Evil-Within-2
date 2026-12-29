package app.tew2.android;

import android.content.Context;
import android.system.Os;
import android.system.OsConstants;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;

/**
 * Links the already staged Proton package into the isolated Bionic ImageFS.
 * This does not create a Wine prefix or launch Wine.
 */
public final class BionicProtonLinker {
    public static final class Result {
        public final boolean linked;
        public final String message;
        Result(boolean linked, String message) {
            this.linked = linked;
            this.message = message;
        }
    }

    private BionicProtonLinker() {}

    public static Result link(Context context) {
        try {
            File files = context.getFilesDir().getCanonicalFile();
            File image = new File(files, "imagefs_bionic").getCanonicalFile();
            File shared = new File(files, "imagefs_shared/proton").getCanonicalFile();
            File imageMarker = new File(image, ".tew2-bionic-imagefs-staged");
            File record = new File(shared, ".tew2-proton-installed");
            if (!imageMarker.isFile() || !new File(image, "usr/bin").isDirectory()) {
                return new Result(false, "ImageFS Bionic no está preparada; no se creó el enlace Proton.");
            }
            if (!record.isFile()) return new Result(false, "No se encontró el registro de Proton instalado.");

            String folder;
            try (InputStream in = new FileInputStream(record)) {
                folder = new String(readLimited(in, 1024), StandardCharsets.UTF_8).trim();
            }
            if (!folder.matches("[A-Za-z0-9._-]{1,160}")) {
                return new Result(false, "El registro de Proton contiene un nombre de carpeta no válido.");
            }

            File proton = new File(shared, folder).getCanonicalFile();
            if (!proton.toPath().startsWith(shared.toPath()) || !new File(proton, ".tew2-proton-verified").isFile()
                    || !new File(proton, "profile.json").isFile()) {
                return new Result(false, "La instalación Proton no superó las comprobaciones previas.");
            }

            JSONObject profile;
            try (InputStream in = new FileInputStream(new File(proton, "profile.json"))) {
                profile = new JSONObject(new String(readLimited(in, 128 * 1024), StandardCharsets.UTF_8));
            }
            String versionName = profile.optString("versionName", "");
            if (!"Proton".equalsIgnoreCase(profile.optString("type", ""))
                    || !versionName.toLowerCase(Locale.ROOT).contains("11.0-3")
                    || !versionName.toLowerCase(Locale.ROOT).contains("arm64ec")) {
                return new Result(false, "El perfil no corresponde a Proton 11.0-3 ARM64EC.");
            }

            JSONObject config = profile.optJSONObject("proton");
            if (config == null) config = profile.optJSONObject("wine");
            if (config == null) return new Result(false, "El perfil no declara las rutas de Wine/Proton.");
            String binPath = config.optString("binPath", "");
            String libPath = config.optString("libPath", "");
            String prefixPack = config.optString("prefixPack", "");
            if (!safeRelativePath(binPath) || !safeRelativePath(libPath) || !safeRelativePath(prefixPack)) {
                return new Result(false, "Las rutas declaradas por profile.json no son válidas.");
            }
            if (!new File(proton, binPath + "/wine").isFile()
                    || !new File(proton, libPath).isDirectory()
                    || !new File(proton, prefixPack).isFile()) {
                return new Result(false, "Faltan Wine, las bibliotecas o el paquete de prefijo en las rutas declaradas por profile.json.");
            }

            if (!versionName.toLowerCase(Locale.ROOT).startsWith("proton")) versionName = "proton-" + versionName;
            if (!versionName.matches("[A-Za-z0-9._-]{1,160}")) {
                return new Result(false, "El nombre de versión Proton no es seguro.");
            }

            File opt = new File(image, "opt");
            if (!opt.exists() && !opt.mkdirs()) return new Result(false, "No se pudo crear imagefs_bionic/opt.");
            int optMode = mode(opt);
            if (!OsConstants.S_ISDIR(optMode) || OsConstants.S_ISLNK(optMode)) {
                return new Result(false, "La carpeta opt de Bionic no es un directorio real.");
            }
            File link = new File(opt, versionName);
            if (Files.isSymbolicLink(link.toPath())) {
                if (link.getCanonicalFile().equals(proton)) {
                    return new Result(true, "Proton 11.0-3 ARM64EC ya está enlazado en Bionic.");
                }
                return new Result(false, "Ya existe un enlace Proton con destino diferente; no se modificó.");
            }
            if (mode(link) != 0 || link.exists()) {
                return new Result(false, "Ya existe una ruta opt/" + versionName + "; no se sobrescribió.");
            }

            Os.symlink(proton.getAbsolutePath(), link.getAbsolutePath());
            if (!Files.isSymbolicLink(link.toPath()) || !link.getCanonicalFile().equals(proton)) {
                return new Result(false, "No se pudo validar el enlace simbólico de Proton.");
            }
            return new Result(true, "Proton 11.0-3 ARM64EC enlazado en imagefs_bionic/opt/" + versionName + ". El prefijo Wine y el lanzador Bionic siguen pendientes.");
        } catch (Exception e) {
            return new Result(false, "No se pudo enlazar Proton en Bionic: " + e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()));
        }
    }

    private static boolean safeRelativePath(String value) {
        return value != null && !value.isEmpty() && !value.startsWith("/")
                && !value.contains("..") && value.indexOf('\\\\') < 0
                && value.matches("[A-Za-z0-9._/-]{1,240}");
    }

    private static int mode(File file) {
        try { return Os.lstat(file.getAbsolutePath()).st_mode; }
        catch (Exception ignored) { return 0; }
    }

    private static byte[] readLimited(InputStream in, int max) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (out.size() + n > max) throw new Exception("Archivo de metadatos demasiado grande.");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }
}
