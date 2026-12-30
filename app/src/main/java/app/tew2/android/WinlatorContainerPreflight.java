package app.tew2.android;

import android.app.Application;
import android.content.Context;
import android.system.Os;
import android.system.OsConstants;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

/**
 * Read-only gate for the pinned Winlator-Ludashi ImageFs/ContainerManager contract.
 *
 * Reports every currently observable blocker in one pass. It intentionally
 * does not create ImageFS markers, containers, HOME directories, or symlinks.
 */
public final class WinlatorContainerPreflight {
    public static final class Result {
        public final boolean ready;
        public final String message;
        public final File imageRoot;
        public final File activeHome;

        private Result(boolean ready, String message, File imageRoot, File activeHome) {
            this.ready = ready;
            this.message = message;
            this.imageRoot = imageRoot;
            this.activeHome = activeHome;
        }
    }

    private WinlatorContainerPreflight() {}

    public static Result inspect(Context context) {
        File files = context.getFilesDir();
        File root = new File(files, "imagefs");
        File version = new File(new File(root, ".winlator"), ".img_version");
        File usrBin = new File(root, "usr/bin");
        File usrLib = new File(root, "usr/lib");
        File home = new File(root, "home");
        File activeHome = new File(home, "xuser");
        File bionicRoot = new File(files, "imagefs_bionic");
        List<String> blockers = new ArrayList<>();

        if (!root.isDirectory()) {
            blockers.add("Falta files/imagefs (ImageFS glibc de Winlator).");
        } else {
            if (!usrBin.isDirectory() || !usrLib.isDirectory()) {
                blockers.add("ImageFS no contiene usr/bin y usr/lib.");
            }
            if (!version.isFile()) {
                blockers.add("Falta .winlator/.img_version; no se fabricará el marcador 26.");
            } else {
                try (BufferedReader reader = new BufferedReader(new FileReader(version))) {
                    String marker = reader.readLine();
                    if (!"26".equals(marker == null ? "" : marker.trim())) {
                        blockers.add("ImageFS no corresponde a Winlator-Ludashi 5.0 (versión 26).");
                    }
                } catch (Exception error) {
                    blockers.add("No se pudo leer el marcador real de ImageFS.");
                }
            }
        }

        if (bionicRoot.isDirectory() && !root.isDirectory()) {
            blockers.add("imagefs_bionic no sustituye al ImageFS glibc de Winlator.");
        }
        if (!home.isDirectory()) {
            blockers.add("Falta imagefs/home; debe inicializarlo el instalador real de Winlator.");
        }

        WinlatorProtonProfile.Result proton = WinlatorProtonProfile.inspect(root);
        if (!proton.valid) {
            blockers.add(proton.message + " No se permite recurrir a otro perfil Wine.");
        }

        verifyEngineJavaContract(context, blockers);

        File nativeDir = new File(context.getApplicationInfo().nativeLibraryDir);
        requireNative(context, blockers, new File(nativeDir, "libwinlator.so"), "libwinlator.so", "libwinlator.so (XServer)");
        requireNative(context, blockers, new File(nativeDir, "libvulkan_renderer.so"), "libvulkan_renderer.so",
                "libvulkan_renderer.so (renderer Vulkan)");
        requireNative(context, blockers, new File(nativeDir, "libfakeinput.so"), "libfakeinput.so",
                "libfakeinput.so (entrada Winlator)");

        boolean activeHomeIsLink = false;
        try {
            int mode = Os.lstat(activeHome.getAbsolutePath()).st_mode;
            activeHomeIsLink = OsConstants.S_ISLNK(mode);
        } catch (Exception missing) {
            // Reported below with the expected ContainerManager-owned HOME alias.
        }
        if (!activeHomeIsLink) {
            blockers.add("No existe el enlace imagefs/home/xuser creado por ContainerManager.");
        } else {
            try {
                File canonicalHome = activeHome.getCanonicalFile();
                File canonicalHomeRoot = home.getCanonicalFile();
                if (!canonicalHome.toPath().startsWith(canonicalHomeRoot.toPath())
                        || !canonicalHome.isDirectory()) {
                    blockers.add("El enlace home/xuser no resuelve a un HOME válido dentro de imagefs/home.");
                }
            } catch (Exception error) {
                blockers.add("No se pudo validar el HOME activo del contenedor.");
            }
        }

        if (!blockers.isEmpty()) {
            StringBuilder message = new StringBuilder(
                    "Contenedor Winlator todavía no listo. Requisitos pendientes:");
            for (String blocker : blockers) message.append("\n• ").append(blocker);
            message.append("\nNo se copiará el juego ni se habilitará JUGAR.");
            return new Result(false, message.toString(), root, activeHome);
        }

        return new Result(true,
                "ImageFS, Proton, API Java de Winlator, XServer, bibliotecas nativas y HOME activo detectados. "
                + "Todavía debe validarse el perfil del contenedor antes de lanzar.",
                root, activeHome);
    }

    /**
     * Confirms that the actual pinned engine classes and callable APIs are in
     * this APK. Source files in the Git submodule alone are not sufficient.
     */
    private static void verifyEngineJavaContract(Context context, List<String> blockers) {
        try {
            ClassLoader loader = context.getClassLoader();
            Class<?> upstreamApplicationClass = Class.forName(
                    "com.winlator.cmod.WinlatorApplication", false, loader);
            if (!Application.class.isAssignableFrom(upstreamApplicationClass)) {
                blockers.add("La clase Application original de Winlator no conserva su contrato.");
            }
            Class<?> applicationClass = Class.forName(
                    "app.tew2.android.Tew2WinlatorApplication", false, loader);
            if (!Application.class.isAssignableFrom(applicationClass)
                    || !applicationClass.isInstance(context.getApplicationContext())) {
                blockers.add("La aplicación Android no está usando el adaptador TEW2 de inicialización Winlator.");
            }

            Class<?> xServer = Class.forName(
                    "com.winlator.cmod.XServerDisplayActivity", false, loader);
            if (!android.app.Activity.class.isAssignableFrom(xServer)) {
                blockers.add("XServerDisplayActivity no es una Activity Android.");
            }

            Class<?> containerManager = Class.forName(
                    "com.winlator.cmod.container.ContainerManager", false, loader);
            Class<?> contentsManager = Class.forName(
                    "com.winlator.cmod.contents.ContentsManager", false, loader);
            Class<?> container = Class.forName(
                    "com.winlator.cmod.container.Container", false, loader);
            Class<?> callback = Class.forName(
                    "com.winlator.cmod.core.Callback", false, loader);

            containerManager.getConstructor(Context.class);
            contentsManager.getConstructor(Context.class);
            Method create = containerManager.getMethod(
                    "createContainerAsync", JSONObject.class, contentsManager, callback);
            Method activate = containerManager.getMethod("activateContainer", container);
            Method getById = containerManager.getMethod("getContainerById", int.class);
            if (create.getReturnType() != Void.TYPE
                    || activate.getReturnType() != Void.TYPE
                    || !container.isAssignableFrom(getById.getReturnType())) {
                blockers.add("La API pública de ContainerManager no coincide con el contrato fijado.");
            }
        } catch (ReflectiveOperationException | LinkageError missing) {
            blockers.add("Falta la API Java real de Winlator (Application, ContainerManager, "
                    + "ContentsManager o XServer); el submódulo fuente no cuenta como integración.");
        }
    }

    /**
     * Android may load uncompressed JNI libraries directly from the APK instead
     * of extracting them into nativeLibraryDir. Check both valid packaging modes.
     */
    private static void requireNative(Context context, List<String> blockers,
            File library, String apkEntryName, String label) {
        if (library.isFile() && library.length() > 0) return;
        android.content.pm.ApplicationInfo info = context.getApplicationInfo();
        List<String> apkPaths = new ArrayList<>();
        if (info.sourceDir != null) apkPaths.add(info.sourceDir);
        if (info.splitSourceDirs != null) {
            for (String split : info.splitSourceDirs) if (split != null) apkPaths.add(split);
        }
        String entryName = "lib/arm64-v8a/" + apkEntryName;
        for (String apkPath : apkPaths) {
            try (ZipFile apk = new ZipFile(apkPath)) {
                java.util.zip.ZipEntry entry = apk.getEntry(entryName);
                if (entry != null && entry.getSize() > 0) return;
            } catch (Exception ignored) {
                // Continue checking the remaining APK/split paths.
            }
        }
        blockers.add("Falta la biblioteca nativa " + label + " en el APK y en nativeLibraryDir.");
    }
}
