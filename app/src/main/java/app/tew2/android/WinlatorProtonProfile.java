package app.tew2.android;

import java.io.File;

/**
 * Resolves only the TEW2-pinned Proton profile.
 * Never delegates unknown identifiers to Winlator's default WineInfo fallback.
 */
public final class WinlatorProtonProfile {
    public static final String IDENTIFIER = "proton-11.0-3-arm64ec";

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
            if (!profile.isDirectory()) return invalid("No está instalado Proton 11.0-3 ARM64EC.");
            File canonicalProfile = profile.getCanonicalFile();
            if (!canonicalProfile.toPath().startsWith(opt.toPath()) || canonicalProfile.equals(opt)) {
                return invalid("La ruta del perfil Proton sale de imagefs/opt.");
            }
            File wine = new File(canonicalProfile, "bin/wine");
            if (!wine.isFile()) return invalid("El perfil Proton 11.0-3 no contiene bin/wine.");
            File canonicalWine = wine.getCanonicalFile();
            if (!canonicalWine.toPath().startsWith(canonicalProfile.toPath()) || !canonicalWine.canExecute()) {
                return invalid("bin/wine no es ejecutable o apunta fuera del perfil 11.0-3.");
            }
            File prefixPack = new File(canonicalProfile, "prefixPack.txz").getCanonicalFile();
            if (!prefixPack.toPath().startsWith(canonicalProfile.toPath()) || !prefixPack.isFile()
                    || prefixPack.length() <= 0) {
                return invalid("El perfil Proton 11.0-3 no contiene prefixPack.txz válido; "
                        + "ContainerManager no podrá preparar el contenedor.");
            }
            return new Result(true, "Perfil fijo Proton 11.0-3 ARM64EC y prefixPack.txz verificados.",
                    canonicalProfile, canonicalWine, prefixPack);
        } catch (Exception error) {
            return invalid("No se pudo resolver Proton 11.0-3: " + error.getMessage());
        }
    }

    private static Result invalid(String message) {
        return new Result(false, message, null, null, null);
    }
}
