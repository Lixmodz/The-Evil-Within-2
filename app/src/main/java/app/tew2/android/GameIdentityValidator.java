package app.tew2.android;

import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Strict allow-list for the single supported title: The Evil Within 2 (2017).
 * This is a structural identity check, not a DRM or ownership bypass.
 */
public final class GameIdentityValidator {
    private static final String[] REQUIRED_ARCHIVES = {
        "box.pkr", "cached.pkr", "common.pkr", "st02_main.pkr", "st03_main.pkr", "title.pkr"
    };
    private static final String[] REQUIRED_FILES = {
        "TEW2.exe", "TEW2.cdx", "bink2w64.dll", "d3dcompiler_47.dll", "steam_api64.dll"
    };
    private static final String[] REQUIRED_DIRECTORIES = {
        "base", "patch", "virtualtextures"
    };

    public static final class Result {
        public final boolean valid;
        public final String message;

        private Result(boolean valid, String message) {
            this.valid = valid;
            this.message = message;
        }
    }

    private GameIdentityValidator() {}

    public static Result validate(DocumentFile root) {
        if (root == null || !root.isDirectory()) return fail("No es una carpeta válida.");
        for (String name : REQUIRED_FILES) {
            if (!hasFile(root, name)) return fail("Falta el archivo característico " + name + ".");
        }
        for (String name : REQUIRED_DIRECTORIES) {
            if (!hasDirectory(root, name)) return fail("Falta la carpeta característica " + name + "/.");
        }
        Set<String> archives = new HashSet<>();
        DocumentFile baseDir = find(root, "base");
        if (baseDir != null && baseDir.isDirectory()) {
            for (DocumentFile child : baseDir.listFiles()) {
                String name = child.getName();
                if (child.isFile() && name != null) archives.add(name.toLowerCase(Locale.ROOT));
            }
        }
        for (String archive : REQUIRED_ARCHIVES) {
            if (!archives.contains(archive)) return fail("Falta el paquete característico base/" + archive + ".");
        }
        return new Result(true, "Estructura de The Evil Within 2 (2017) reconocida.");
    }

    public static Result validate(File root) {
        if (root == null || !root.isDirectory()) return fail("No es una carpeta válida.");
        for (String name : REQUIRED_FILES) {
            if (!hasFile(root, name)) return fail("Falta el archivo característico " + name + ".");
        }
        for (String name : REQUIRED_DIRECTORIES) {
            if (!hasDirectory(root, name)) return fail("Falta la carpeta característica " + name + "/.");
        }
        File base = find(root, "base");
        for (String archive : REQUIRED_ARCHIVES) {
            if (base == null || !base.isDirectory() || !hasFile(base, archive)) {
                return fail("Falta el paquete característico base/" + archive + ".");
            }
        }
        return new Result(true, "Estructura de The Evil Within 2 (2017) reconocida.");
    }

    private static boolean hasFile(File root, String name) {
        File item = find(root, name);
        return item != null && item.isFile();
    }

    private static boolean hasDirectory(File root, String name) {
        File item = find(root, name);
        return item != null && item.isDirectory();
    }

    private static File find(File root, String expected) {
        if (root == null || !root.isDirectory()) return null;
        File[] children = root.listFiles();
        if (children == null) return null;
        for (File child : children) {
            if (child.getName().equalsIgnoreCase(expected)) return child;
        }
        return null;
    }

    private static boolean hasFile(DocumentFile root, String name) {
        DocumentFile item = find(root, name);
        return item != null && item.isFile();
    }

    private static boolean hasDirectory(DocumentFile root, String name) {
        DocumentFile item = find(root, name);
        return item != null && item.isDirectory();
    }

    private static DocumentFile find(DocumentFile root, String expected) {
        if (root == null || !root.isDirectory()) return null;
        for (DocumentFile child : root.listFiles()) {
            String name = child.getName();
            if (name != null && name.equalsIgnoreCase(expected)) return child;
        }
        return null;
    }

    private static Result fail(String message) {
        return new Result(false, message);
    }
}
