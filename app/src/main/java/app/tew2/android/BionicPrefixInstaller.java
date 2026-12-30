package app.tew2.android;

import android.content.Context;
import android.os.StatFs;
import android.system.Os;
import android.system.OsConstants;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Creates the Bionic ARM64EC prefix from Proton's own prefixPack.txz and
 * activates the pinned FEXCore and DXVK DLLs inside that prefix.
 *
 * It deliberately does not install GameNative's proprietary libredirect.so.
 */
public final class BionicPrefixInstaller {
    private static final String FEX_VERSION = "2611-ae495b971";
    private static final String DXVK_VERSION = "2.6-2-gplasync";
    private static final long MIN_FREE_BYTES = 1024L * 1024L * 1024L;
    private static final long MAX_PREFIX_BYTES = 2L * 1024L * 1024L * 1024L;
    private static final int MAX_ENTRIES = 200000;

    public static final class Result {
        public final boolean activated;
        public final String message;
        Result(boolean activated, String message) {
            this.activated = activated;
            this.message = message;
        }
    }

    private static final class PendingLink {
        final File output;
        final String target;
        PendingLink(File output, String target) {
            this.output = output;
            this.target = target;
        }
    }

    private BionicPrefixInstaller() {}

    public static Result install(Context context) {
        File work = null;
        try {
            File files = context.getFilesDir().getCanonicalFile();
            File image = new File(files, "imagefs_bionic").getCanonicalFile();
            File home = new File(image, "home/xuser");
            File prefix = new File(home, ".wine");
            File fex = new File(files, "installed_components/fexcore/" + FEX_VERSION);
            File dxvk = new File(files, "installed_components/dxvk/" + DXVK_VERSION);

            if (!new File(image, ".tew2-bionic-imagefs-staged").isFile()
                    || !new File(image, "usr/bin").isDirectory()) {
                return new Result(false, "ImageFS Bionic no está instalada.");
            }
            if (!new File(fex, "system32/libarm64ecfex.dll").isFile()
                    || !new File(fex, "system32/libwow64fex.dll").isFile()
                    || !new File(fex, "profile.json").isFile()) {
                return new Result(false, "FEXCore no está completo; no se modificó el prefijo.");
            }
            if (!new File(dxvk, ".tew2-dxvk-staged").isFile()
                    || !new File(dxvk, "x64/d3d11.dll").isFile()
                    || !new File(dxvk, "x64/dxgi.dll").isFile()) {
                return new Result(false, "DXVK no está completo; no se modificó el prefijo.");
            }
            if (!home.isDirectory() && !home.mkdirs() && !home.isDirectory()) {
                return new Result(false, "No se pudo crear HOME de Bionic.");
            }

            File installedMarker = new File(prefix, ".tew2-runtime-activated");
            if (installedMarker.isFile()
                    && new File(prefix, "drive_c/windows/system32/libarm64ecfex.dll").isFile()
                    && new File(prefix, "drive_c/windows/system32/libwow64fex.dll").isFile()
                    && new File(prefix, "drive_c/windows/system32/d3d11.dll").isFile()
                    && new File(prefix, "drive_c/windows/system32/dxgi.dll").isFile()) {
                writeLaunchConfig(files);
                return new Result(true, "El prefijo Bionic ya contiene FEXCore " + FEX_VERSION + " y DXVK " + DXVK_VERSION + ".");
            }
            if (prefix.exists() || mode(prefix) != 0) {
                return new Result(false, "Ya existe un prefijo .wine sin el marcador de esta instalación. Se conserva intacto para no borrar datos.");
            }

            StatFs stat = new StatFs(files.getAbsolutePath());
            if (stat.getAvailableBytes() < MIN_FREE_BYTES) {
                return new Result(false, "Se requiere al menos 1 GB libre para crear el prefijo Bionic.");
            }

            File shared = new File(files, "imagefs_shared/proton");
            File record = new File(shared, ".tew2-proton-installed");
            if (!record.isFile()) return new Result(false, "No se encontró el registro de Proton.");
            String folder = readText(record, 1024).trim();
            if (!folder.matches("[A-Za-z0-9._-]{1,160}")) {
                return new Result(false, "El registro de Proton contiene una ruta no válida.");
            }
            File proton = new File(shared, folder).getCanonicalFile();
            if (!proton.toPath().startsWith(shared.getCanonicalFile().toPath())
                    || !new File(proton, ".tew2-proton-verified").isFile()) {
                return new Result(false, "La instalación de Proton no superó la validación.");
            }

            JSONObject profile = new JSONObject(readText(new File(proton, "profile.json"), 128 * 1024));
            JSONObject wine = profile.optJSONObject("proton");
            if (wine == null) wine = profile.optJSONObject("wine");
            if (wine == null) return new Result(false, "El perfil Proton no declara sus rutas.");
            String prefixPackPath = wine.optString("prefixPack", "");
            if (!safeRelative(prefixPackPath)) return new Result(false, "La ruta prefixPack de Proton no es válida.");
            File prefixPack = new File(proton, prefixPackPath).getCanonicalFile();
            if (!prefixPack.toPath().startsWith(proton.toPath()) || !prefixPack.isFile()) {
                return new Result(false, "No se encontró prefixPack.txz dentro de Proton.");
            }

            work = new File(context.getCacheDir(), "bionic-prefix-setup");
            deleteTree(work);
            if (!work.mkdirs() && !work.isDirectory()) {
                return new Result(false, "No se pudo crear el área temporal del prefijo.");
            }
            File extracted = new File(work, "extracted");
            if (!extracted.mkdirs() && !extracted.isDirectory()) {
                return new Result(false, "No se pudo crear el directorio de extracción.");
            }
            extractPrefixPack(prefixPack, extracted, context);

            File prefixRoot = locatePrefixRoot(extracted);
            if (prefixRoot == null) {
                return new Result(false, "prefixPack.txz no contiene system.reg, user.reg y drive_c/windows.");
            }

            File ready = new File(work, "prefix-ready");
            if (!prefixRoot.equals(ready) && !prefixRoot.renameTo(ready)) {
                return new Result(false, "No se pudo preparar el prefijo extraído.");
            }
            File system32 = new File(ready, "drive_c/windows/system32");
            int system32Mode = mode(system32);
            if (!OsConstants.S_ISDIR(system32Mode) || OsConstants.S_ISLNK(system32Mode)) {
                return new Result(false, "La carpeta system32 del prefijo no es un directorio real.");
            }

            copyReplace(new File(fex, "system32/libarm64ecfex.dll"), new File(system32, "libarm64ecfex.dll"));
            copyReplace(new File(fex, "system32/libwow64fex.dll"), new File(system32, "libwow64fex.dll"));

            File dxvkX64 = new File(dxvk, "x64");
            File[] dlls = dxvkX64.listFiles((dir, name) -> name.toLowerCase(java.util.Locale.ROOT).endsWith(".dll"));
            if (dlls == null || dlls.length < 2) {
                return new Result(false, "No se encontraron DLL x64 válidas de DXVK.");
            }
            for (File dll : dlls) {
                if (!dll.isFile() || dll.length() <= 0 || dll.length() > 128L * 1024L * 1024L) {
                    return new Result(false, "Una DLL DXVK tiene un tamaño no válido: " + dll.getName());
                }
                copyReplace(dll, new File(system32, dll.getName()));
            }

            File marker = new File(ready, ".tew2-runtime-activated");
            String state = "prefixPack=" + prefixPackPath + "\n"
                    + "fexcore=" + FEX_VERSION + "\n"
                    + "dxvk=" + DXVK_VERSION + "\n"
                    + "HODLL64=libarm64ecfex.dll\n"
                    + "HODLL=libwow64fex.dll\n"
                    + "WINEDLLOVERRIDES=d3d8,d3d9,d3d10core,d3d11,dxgi=n,b\n"
                    + "libredirect=not-included (proprietary upstream component)\n";
            try (FileOutputStream out = new FileOutputStream(marker)) {
                out.write(state.getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }

            if (!ready.renameTo(prefix)) {
                return new Result(false, "Los componentes se prepararon, pero no se pudo mover el prefijo a HOME/.wine.");
            }
            writeLaunchConfig(files);
            deleteTree(work);
            return new Result(true, "Prefijo Bionic creado desde prefixPack.txz; FEXCore " + FEX_VERSION
                    + " y " + dlls.length + " DLL de DXVK " + DXVK_VERSION
                    + " instaladas en drive_c/windows/system32. La configuración de lanzamiento quedó guardada.");
        } catch (Exception e) {
            return new Result(false, "No se pudo activar el prefijo Bionic: "
                    + e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()));
        } finally {
            if (work != null) deleteTree(work);
        }
    }

    private static void extractPrefixPack(File archive, File destination, Context context) throws Exception {
        Path root = destination.getCanonicalFile().toPath();
        List<PendingLink> links = new ArrayList<>();
        long total = 0;
        int count = 0;
        try (InputStream raw = new BufferedInputStream(new FileInputStream(archive));
             InputStream xz = new XZCompressorInputStream(raw);
             TarArchiveInputStream tar = new TarArchiveInputStream(xz)) {
            TarArchiveEntry entry;
            byte[] buffer = new byte[32768];
            while ((entry = tar.getNextTarEntry()) != null) {
                if (++count > MAX_ENTRIES) throw new Exception("prefixPack contiene demasiadas entradas.");
                if (!tar.canReadEntryData(entry)) throw new Exception("Entrada prefixPack no legible.");
                String name = entry.getName() == null ? "" : entry.getName().replace('\\', '/');
                while (name.startsWith("./")) name = name.substring(2);
                if (name.isEmpty() || name.equals(".")) continue;
                Path outputPath = root.resolve(name).normalize();
                if (name.startsWith("/") || !outputPath.startsWith(root)) {
                    throw new Exception("Ruta fuera del prefijo rechazada.");
                }
                File output = outputPath.toFile();
                if (entry.isDirectory()) {
                    if (!output.isDirectory() && !output.mkdirs() && !output.isDirectory()) {
                        throw new Exception("No se pudo crear un directorio del prefijo.");
                    }
                } else if (entry.isLink()) {
                    throw new Exception("prefixPack contiene un hardlink no compatible; extracción detenida.");
                } else if (entry.isSymbolicLink()) {
                    String target = entry.getLinkName() == null ? "" : entry.getLinkName().replace('\\', '/');
                    if (target.isEmpty()) throw new Exception("Enlace simbólico vacío.");
                    if (target.startsWith("/")) {
                        String rel = root.relativize(outputPath).toString().replace('\\', '/');
                        String normalizedRel = rel.startsWith(".wine/")
                                ? rel.substring(".wine/".length()) : rel;
                        if (normalizedRel.equalsIgnoreCase("dosdevices/z:") && target.equals("/")) {
                            // Standard Wine Z: maps to the Linux filesystem root.
                            links.add(new PendingLink(output, "/"));
                        } else if (normalizedRel.equalsIgnoreCase("dosdevices/z:")
                                && target.equals("/data/user/0/com.winlator.cmod/files/imagefs/home/xuser/../../..")) {
                            // Legacy Winlator Z: target resolving to the old
                            // ImageFS root. Remap to this app's Bionic root.
                            links.add(new PendingLink(output, "../../../../"));
                        } else if (normalizedRel.equalsIgnoreCase("dosdevices/z:")
                                && target.equals("/data/user/0/com.winlator.cmod/files/imagefs/home/xuser-1/../..")) {
                            // This prefix variant resolves to the old
                            // ImageFS home directory; preserve that meaning
                            // inside the app's Bionic ImageFS.
                            links.add(new PendingLink(output, "../../../../home"));
                        } else if (normalizedRel.equalsIgnoreCase("dosdevices/d:")
                                && target.equals("/storage/emulated/0/Download")) {
                            // After the extracted .wine directory is moved to
                            // HOME/.wine, this relative target resolves to
                            // HOME/games/TheEvilWithin2 without a host path.
                            links.add(new PendingLink(output, "../../../games/TheEvilWithin2"));
                        } else if (normalizedRel.equalsIgnoreCase("dosdevices/e:")
                                && target.equals("/data/data/com.winlator.cmod/storage")) {
                            // Remap Winlator's old private storage drive to
                            // this app's own private files/storage directory.
                            File appStorage = new File(context.getFilesDir(), "storage");
                            if (!appStorage.isDirectory() && !appStorage.mkdirs()
                                    && !appStorage.isDirectory()) {
                                throw new Exception("No se pudo crear el almacenamiento privado para E:.");
                            }
                            links.add(new PendingLink(output, "../../../../../storage"));
                        } else {
                            throw new Exception("Enlace absoluto no permitido en prefixPack: "
                                    + rel + " -> " + target);
                        }
                    } else {
                        Path resolved = outputPath.getParent().resolve(target).normalize();
                        if (!resolved.startsWith(root)) throw new Exception("Enlace simbólico fuera del prefijo rechazado.");
                        links.add(new PendingLink(output, target));
                    }
                } else if (entry.isFile()) {
                    if (entry.getSize() < 0) throw new Exception("Tamaño de archivo inválido.");
                    total += entry.getSize();
                    if (total > MAX_PREFIX_BYTES) throw new Exception("prefixPack supera el límite de extracción.");
                    File parent = output.getParentFile();
                    if (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) {
                        throw new Exception("No se pudo crear una carpeta del prefijo.");
                    }
                    try (FileOutputStream rawOut = new FileOutputStream(output);
                         BufferedOutputStream out = new BufferedOutputStream(rawOut)) {
                        int n;
                        while ((n = tar.read(buffer)) != -1) out.write(buffer, 0, n);
                        out.flush();
                        rawOut.getFD().sync();
                    }
                    int permissions = (int) (entry.getMode() & 0777);
                    if (permissions != 0) Os.chmod(output.getAbsolutePath(), permissions);
                }
            }
        }
        for (PendingLink link : links) {
            if (mode(link.output) != 0 || link.output.exists()) {
                throw new Exception("Ruta de enlace duplicada dentro de prefixPack.");
            }
            ensureRealParent(destination, link.output.getParentFile());
            Os.symlink(link.target, link.output.getAbsolutePath());
        }
    }

    private static void ensureRealParent(File root, File parent) throws Exception {
        Path base = root.getCanonicalFile().toPath();
        Path parentPath = parent.getCanonicalFile().toPath();
        if (!parentPath.startsWith(base)) throw new Exception("Padre de enlace fuera del prefijo.");
        Path relative = base.relativize(parentPath);
        File current = root;
        for (Path part : relative) {
            current = new File(current, part.toString());
            int m = mode(current);
            if (!OsConstants.S_ISDIR(m) || OsConstants.S_ISLNK(m)) {
                throw new Exception("El padre de un enlace no es un directorio real.");
            }
        }
    }

    private static File locatePrefixRoot(File extracted) {
        File[] candidates = {
                extracted,
                new File(extracted, ".wine"),
                new File(extracted, "home/xuser/.wine"),
                new File(extracted, "xuser/.wine")
        };
        for (File candidate : candidates) {
            if (new File(candidate, "system.reg").isFile()
                    && new File(candidate, "user.reg").isFile()
                    && new File(candidate, "drive_c/windows/system32").isDirectory()) {
                return candidate;
            }
        }
        return null;
    }

    private static void copyReplace(File source, File destination) throws Exception {
        File parent = destination.getParentFile();
        File temp = new File(parent, destination.getName() + ".tew2-new");
        if (temp.exists() || mode(temp) != 0) throw new Exception("Existe un archivo temporal inesperado.");
        try (InputStream in = new BufferedInputStream(new FileInputStream(source));
             FileOutputStream raw = new FileOutputStream(temp);
             OutputStream out = new BufferedOutputStream(raw)) {
            byte[] buffer = new byte[32768];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            out.flush();
            raw.getFD().sync();
        }
        Os.chmod(temp.getAbsolutePath(), 0644);
        if (mode(destination) != 0 && !OsConstants.S_ISREG(mode(destination))
                && !OsConstants.S_ISLNK(mode(destination))) {
            temp.delete();
            throw new Exception("El destino de una DLL no es un archivo normal.");
        }
        Os.rename(temp.getAbsolutePath(), destination.getAbsolutePath());
    }

    private static void writeLaunchConfig(File files) throws Exception {
        JSONObject config = new JSONObject();
        config.put("variant", "bionic");
        config.put("winePrefix", new File(files, "imagefs_bionic/home/xuser/.wine").getAbsolutePath());
        config.put("home", new File(files, "imagefs_bionic/home/xuser").getAbsolutePath());
        config.put("proton", "11.0-7-arm64ec");
        config.put("fexcore", FEX_VERSION);
        config.put("dxvk", DXVK_VERSION);
        config.put("HODLL64", "libarm64ecfex.dll");
        config.put("HODLL", "libwow64fex.dll");
        config.put("WINEDLLOVERRIDES", "d3d8,d3d9,d3d10core,d3d11,dxgi=n,b");
        config.put("libredirectIncluded", false);
        File gameDirectory = new File(files, "imagefs_bionic/home/xuser/games/TheEvilWithin2");
        if (new File(gameDirectory, ".tew2-game-copy-ready").isFile()
                && new File(gameDirectory, "TEW2.exe").isFile()) {
            config.put("gameDirectory", gameDirectory.getAbsolutePath());
            config.put("gameExecutable", new File(gameDirectory, "TEW2.exe").getAbsolutePath());
        }
        File output = new File(files, "runtime-config-bionic.json");
        try (FileOutputStream out = new FileOutputStream(output)) {
            out.write(config.toString(2).getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
    }

    private static boolean safeRelative(String value) {
        return value != null && !value.isEmpty() && !value.startsWith("/")
                && !value.contains("..") && value.indexOf('\\') < 0
                && value.matches("[A-Za-z0-9._/-]{1,240}");
    }

    private static String readText(File file, int limit) throws Exception {
        try (InputStream in = new FileInputStream(file);
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
                if (out.size() + n > limit) throw new Exception("Archivo de metadatos demasiado grande.");
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static int mode(File file) {
        try { return Os.lstat(file.getAbsolutePath()).st_mode; }
        catch (Exception ignored) { return 0; }
    }

    private static void deleteTree(File file) {
        if (file == null) return;
        int m = mode(file);
        if (m == 0) return;
        if (OsConstants.S_ISDIR(m) && !OsConstants.S_ISLNK(m)) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteTree(child);
        }
        file.delete();
    }
}
