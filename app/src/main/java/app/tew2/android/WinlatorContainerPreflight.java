package app.tew2.android;

import android.content.Context;
import android.system.Os;
import android.system.OsConstants;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/**
 * Read-only gate for the pinned Winlator-Ludashi ImageFs/ContainerManager contract.
 *
 * This class intentionally does not create ImageFS markers, containers, home
 * directories, or symlinks. Those must be produced by the real upstream
 * installer and ContainerManager once their complete runtime is migrated.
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
        File proton11_0_3 = new File(root, "opt/proton-11.0-3-arm64ec");
        File protonWine = new File(proton11_0_3, "bin/wine");
        File nativeDir = new File(context.getApplicationInfo().nativeLibraryDir);
        File nativeXServer = new File(nativeDir, "libwinlator.so");
        File nativeRenderer = new File(nativeDir, "libvulkan_renderer.so");
        File nativeInput = new File(nativeDir, "libfakeinput.so");
        File bionicRoot = new File(files, "imagefs_bionic");

        if (bionicRoot.isDirectory() && !root.isDirectory()) {
            return blocked(root, activeHome,
                    "Solo existe imagefs_bionic. Esa imagen Bionic aislada no es el ImageFS "
                    + "glibc que espera Winlator-Ludashi; no se puede crear un contenedor sobre ella.");
        }
        if (!root.isDirectory() || !version.isFile() || !usrBin.isDirectory() || !usrLib.isDirectory()) {
            return blocked(root, activeHome,
                    "Falta el ImageFS Winlator completo en files/imagefs (incluido "
                    + ".winlator/.img_version). No se escribirá un marcador inventado.");
        }
        // This app is pinned to Winlator-Ludashi 5.0, whose ImageFS contract
        // is version 26. Presence of a marker alone is not proof of compatibility.
        try (BufferedReader reader = new BufferedReader(new FileReader(version))) {
            String marker = reader.readLine();
            if (!"26".equals(marker == null ? "" : marker.trim())) {
                return blocked(root, activeHome,
                        "La versión ImageFS no coincide con Winlator-Ludashi 5.0 (se requiere 26).");
            }
        } catch (Exception invalidMarker) {
            return blocked(root, activeHome, "No se pudo leer el marcador de versión real de ImageFS.");
        }
        if (!home.isDirectory()) {
            return blocked(root, activeHome,
                    "ImageFS existe, pero falta home/. El contenedor debe crearse con ContainerManager.");
        }

        // Winlator-Ludashi 5.0 defaults to Proton 11.0-7. TEW2 is pinned to
        // 11.0-3, so never accept the engine default as an implicit fallback.
        if (!proton11_0_3.isDirectory() || !protonWine.isFile()) {
            return blocked(root, activeHome,
                    "Falta Proton 11.0-3 ARM64EC dentro de imagefs/opt/proton-11.0-3-arm64ec. "
                    + "Winlator-Ludashi 5.0 usa 11.0-7 como predeterminado; no se aceptará ese fallback.");
        }

        // Verify that the real upstream display activity and Vulkan renderer
        // are compiled into this APK before allowing container staging.
        try {
            Class.forName("com.winlator.cmod.XServerDisplayActivity", false,
                    context.getClassLoader());
        } catch (ClassNotFoundException | LinkageError missing) {
            return blocked(root, activeHome,
                    "Falta XServerDisplayActivity compilada dentro del APK TEW2.");
        }
        if (!nativeXServer.isFile() || !nativeRenderer.isFile() || !nativeInput.isFile()) {
            return blocked(root, activeHome,
                    "Faltan bibliotecas nativas del motor Winlator (libwinlator.so, "
                    + "libvulkan_renderer.so o libfakeinput.so). No se considera integrado XServer/Vulkan/entrada.");
        }

        int mode;
        try {
            mode = Os.lstat(activeHome.getAbsolutePath()).st_mode;
        } catch (Exception missing) {
            return blocked(root, activeHome,
                    "No existe el alias home/xuser activo. Primero debe crearse y activarse "
                    + "un contenedor real con ContainerManager.");
        }
        if (!OsConstants.S_ISLNK(mode)) {
            return blocked(root, activeHome,
                    "home/xuser no es el enlace simbólico activo que administra ContainerManager. "
                    + "Se evita copiar el juego en una ruta incorrecta.");
        }

        try {
            File canonicalHome = activeHome.getCanonicalFile();
            File canonicalHomeRoot = home.getCanonicalFile();
            if (!canonicalHome.toPath().startsWith(canonicalHomeRoot.toPath())
                    || !canonicalHome.isDirectory()) {
                return blocked(root, activeHome,
                        "El alias home/xuser apunta fuera de home o no resuelve a un directorio válido.");
            }
        } catch (Exception error) {
            return blocked(root, activeHome, "No se pudo validar el HOME activo del contenedor.");
        }

        return new Result(true, "ImageFS y alias HOME detectados. Aún debe validarse el perfil Proton "
                + "del contenedor antes de lanzar.", root, activeHome);
    }

    private static Result blocked(File root, File activeHome, String message) {
        return new Result(false, message, root, activeHome);
    }
}
