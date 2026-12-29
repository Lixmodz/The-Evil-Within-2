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
        "common.pkr", "cached.pkr", "title.pkr"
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
        boolean exe = hasFile(root, "TEW2.exe");
        boolean base = hasDirectory(root, "base");
        boolean cdx = hasFile(root, "TEW2.cdx");
        Set<String> archives = new HashSet<>();
        DocumentFile baseDir = find(root, "base");
        if (baseDir != null && baseDir.isDirectory()) {
            for (DocumentFile child : baseDir.listFiles()) {
                String name = child.getName();
                if (child.isFile() && name != null) archives.add(name.toLowerCase(Locale.ROOT));
            }
        }
        if (!exe) return fail("Falta el ejecutable TEW2.exe.");
        if (!cdx) return fail("Falta el archivo de identificación TEW2.cdx.");
        if (!base) return fail("Falta la carpeta base/.");
        for (String archive : REQUIRED_ARCHIVES) {
            if (!archives.contains(archive)) return fail("Falta el paquete identificador base/" + archive + ".");
        }
        return new Result(true, "Firma estructural de The Evil Within 2 reconocida.");
    }

    public static Result validate(File root) {
        if (root == null || !root.isDirectory()) return fail("No es una carpeta válida.");
        if (!new File(root, "TEW2.exe").isFile()) return fail("Falta el ejecutable TEW2.exe.");
        if (!new File(root, "TEW2.cdx").isFile()) return fail("Falta el archivo de identificación TEW2.cdx.");
        File base = new File(root, "base");
        if (!base.isDirectory()) return fail("Falta la carpeta base/.");
        for (String archive : REQUIRED_ARCHIVES) {
            if (!new File(base, archive).isFile()) return fail("Falta el paquete identificador base/" + archive + ".");
        }
        return new Result(true, "Firma estructural de The Evil Within 2 reconocida.");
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
