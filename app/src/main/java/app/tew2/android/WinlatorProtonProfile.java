package app.tew2.android;

import java.io.File;

/**
 * Resolves only the TEW2-pinned Proton profile.
 * Never delegates unknown identifiers to Winlator's default WineInfo fallback.
 */
public final class WinlatorProtonProfile {
    public static final String IDENTIFIER = "proton-11.0-7-arm64ec";

    public static final class Result {
        public final boolean valid;
        public final String message;
        public final File packageDirectory;
        public final File wineExecutable;
        public final File prefixPack;

        private Result(boolean valid, String message, File packageDirectory, File wineExecutable, File prefixPack) {
            this.valid = valid;
            this.message = message;
            this.packageDirectory = packageDirectory;
            this.wineExecutable = wineExecutable;
            this.prefixPack = prefixPack;
        }
    }

    private WinlatorProtonProfile() {}

    public static Result inspect(File imageRoot) {
        if (imageRoot == null || !imageRoot.isDirectory()) {
            return invalid("No existe el ImageFS glibc.");
        }
        try {
            File root = imageRoot.getCanonicalFile();
            File opt = new File(root, "opt").getCanonicalFile();
            if (!opt.toPath().startsWith(root.toPath()) || opt.equals(root)) {
                return invalid("La carpeta imagefs/opt sale de la raíz privada de ImageFS.");
            }
            File profile = new File(opt, IDENTIFIER);
            if (!profile.isDirectory()) return invalid("No está instalado Proton 11.0-7 ARM64EC.");
            File canonicalProfile = profile.getCanonicalFile();
            if (!canonicalProfile.toPath().startsWith(opt.toPath()) || canonicalProfile.equals(opt)) {
                return invalid("La ruta del perfil Proton sale de imagefs/opt.");
            }
            File wine = new File(canonicalProfile, "bin/wine");
            if (!wine.isFile()) return invalid("El perfil Proton 11.0-7 no contiene bin/wine.");
            File canonicalWine = wine.getCanonicalFile();
            if (!canonicalWine.toPath().startsWith(canonicalProfile.toPath()) || !canonicalWine.canExecute()) {
                return invalid("bin/wine no es ejecutable o apunta fuera del perfil 11.0-7.");
            }
            File prefixPack = new File(canonicalProfile, "prefixPack.txz").getCanonicalFile();
            if (!prefixPack.toPath().startsWith(canonicalProfile.toPath()) || !prefixPack.isFile()
                    || prefixPack.length() <= 0) {
                return invalid("El perfil Proton 11.0-7 no contiene prefixPack.txz válido; "
                        + "ContainerManager no podrá preparar el contenedor.");
            }
            // ContainerManager.extractContainerPatternFile copies common DLLs
            // from these exact Wine directories when creating an ARM64EC prefix.
            File arm64Windows = new File(canonicalProfile, "lib/wine/aarch64-windows");
            File wow64Windows = new File(canonicalProfile, "lib/wine/i386-windows");
            if (!hasFilesInside(canonicalProfile, arm64Windows)
                    || !hasFilesInside(canonicalProfile, wow64Windows)) {
                return invalid("Proton 11.0-7 no contiene los directorios aarch64-windows e i386-windows que requiere ContainerManager.");
            }
            return new Result(true,
                    "Proton 11.0-7 ARM64EC, prefixPack.txz y DLL comunes para ContainerManager verificados.",
                    canonicalProfile, canonicalWine, prefixPack);
        } catch (Exception error) {
            return invalid("No se pudo resolver Proton 11.0-7: " + error.getMessage());
        }
    }

    private static boolean hasFilesInside(File profileRoot, File directory) {
        try {
            File canonical = directory.getCanonicalFile();
            if (!canonical.toPath().startsWith(profileRoot.toPath()) || !canonical.isDirectory()) return false;
            File[] files = canonical.listFiles();
            return files != null && files.length > 0;
        } catch (Exception invalidPath) {
            return false;
        }
    }

    private static Result invalid(String message) {
        return new Result(false, message, null, null, null);
    }
}
