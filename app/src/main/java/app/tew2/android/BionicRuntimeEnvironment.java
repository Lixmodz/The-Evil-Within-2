package app.tew2.android;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds the Bionic guest environment from the staged TEW2 paths.
 *
 * DISPLAY is intentionally opt-in: callers may set it only after the X server
 * has actually started. This class does not start X11 or claim that rendering
 * is available.
 */
public final class BionicRuntimeEnvironment {
    private BionicRuntimeEnvironment() {}

    public static Map<String, String> build(
            File imageRoot,
            File home,
            File prefix,
            File protonBin,
            File protonLibs,
            boolean displayReady) throws Exception {
        File image = imageRoot.getCanonicalFile();
        File guestHome = home.getCanonicalFile();
        File winePrefix = prefix.getCanonicalFile();
        File bin = protonBin.getCanonicalFile();
        File libs = protonLibs.getCanonicalFile();

        requireDirectory(image, "ImageFS Bionic");
        requireDirectory(guestHome, "HOME Bionic");
        requireDirectory(winePrefix, "prefijo Wine");
        requireDirectory(bin, "bin de Proton");
        requireDirectory(libs, "bibliotecas de Proton");

        File usr = new File(image, "usr");
        File usrBin = new File(usr, "bin");
        File usrLib = new File(usr, "lib");
        File usrLib64 = new File(usr, "lib64");
        File temp = new File(usr, "tmp");
        if (!temp.isDirectory() && !temp.mkdirs() && !temp.isDirectory()) {
            throw new Exception("No se pudo crear usr/tmp.");
        }

        String libraryPath = libs.getAbsolutePath()
                + ":" + usrLib.getAbsolutePath()
                + ":" + usrLib64.getAbsolutePath()
                + ":/system/lib64";

        Map<String, String> env = new LinkedHashMap<>();
        env.put("HOME", guestHome.getAbsolutePath());
        env.put("USER", "xuser");
        env.put("TMPDIR", temp.getAbsolutePath());
        env.put("WINEPREFIX", winePrefix.getAbsolutePath());
        env.put("PATH", usrBin.getAbsolutePath() + ":" + bin.getAbsolutePath() + ":/system/bin");
        env.put("LD_LIBRARY_PATH", libraryPath);
        env.put("HODLL64", "libarm64ecfex.dll");
        env.put("HODLL", "libwow64fex.dll");
        env.put("WINEDLLOVERRIDES", "d3d8,d3d9,d3d10core,d3d11,dxgi=n,b");
        env.put("PREFIX", usr.getAbsolutePath());
        env.put("WINE_NO_DUPLICATE_EXPLORER", "1");
        env.put("WINEDEBUG", "-all");
        env.put("FONTCONFIG_PATH", new File(usr, "etc/fonts").getAbsolutePath());
        env.put("XDG_DATA_DIRS", new File(usr, "share").getAbsolutePath());
        env.put("XDG_CONFIG_DIRS", new File(usr, "etc/xdg").getAbsolutePath());
        env.put("GST_PLUGIN_PATH", new File(usrLib, "gstreamer-1.0").getAbsolutePath());

        // Match GameNative's internal-storage Bionic path: preload only
        // libraries that are actually installed; never invent missing shims.
        StringBuilder preload = new StringBuilder();
        appendExisting(preload, new File(usrLib, "libandroid-sysvshm.so"));
        appendExisting(preload, new File(usrLib, "libredirect-bionic-wx-minimal.so"));
        if (preload.length() > 0) env.put("LD_PRELOAD", preload.toString());

        if (displayReady) env.put("DISPLAY", ":0");
        return env;
    }

    private static void appendExisting(StringBuilder value, File library) {
        if (!library.isFile()) return;
        if (value.length() > 0) value.append(':');
        value.append(library.getAbsolutePath());
    }

    private static void requireDirectory(File directory, String label) throws Exception {
        if (!directory.isDirectory()) {
            throw new Exception(label + " no está disponible: " + directory.getAbsolutePath());
        }
    }
}
