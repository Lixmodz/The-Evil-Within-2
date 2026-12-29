package app.tew2.android;

import android.content.Context;

/**
 * Stages the pinned runtime packages in a deterministic order.
 * Package staging and Wine diagnostics are not equivalent to a working game.
 */
public final class RuntimePackageCoordinator {
    public interface Callback {
        void onProgress(String message);
        void onPackagesStaged(String message);
        void onComplete(boolean success, String message);
    }

    private RuntimePackageCoordinator() {}

    public static void prepare(Context context, Callback callback) {
        ProtonInstaller.install(context, new ProtonInstaller.Callback() {
            @Override public void onProgress(String message) {
                progress(callback, message);
            }

            @Override public void onComplete(ProtonInstaller.Result proton) {
                if (!proton.staged) {
                    complete(callback, false, proton.message);
                    return;
                }
                progress(callback, "Proton preparado. Instalando FEXCore…");
                FexCoreInstaller.install(context, new FexCoreInstaller.Callback() {
                    @Override public void onProgress(String message) {
                        progress(callback, message);
                    }

                    @Override public void onComplete(FexCoreInstaller.Result fex) {
                        if (!fex.staged) {
                            complete(callback, false, fex.message);
                            return;
                        }
                        progress(callback, "FEXCore preparado. Instalando DXVK…");
                        DxvkInstaller.install(context, new DxvkInstaller.Callback() {
                            @Override public void onProgress(String message) {
                                progress(callback, message);
                            }

                            @Override public void onComplete(DxvkInstaller.Result dxvk) {
                                if (!dxvk.staged) {
                                    complete(callback, false, dxvk.message);
                                    return;
                                }
                                progress(callback, "Instalando ImageFS Bionic aislado…");
                                BionicImageFsInstaller.install(context, new BionicImageFsInstaller.Callback() {
                                    @Override public void onProgress(String message) {
                                        progress(callback, message);
                                    }

                                    @Override public void onComplete(BionicImageFsInstaller.Result imageFs) {
                                        if (!imageFs.staged) {
                                            complete(callback, false, imageFs.message);
                                            return;
                                        }
                                        progress(callback, "Enlazando Proton dentro de Bionic…");
                                        BionicProtonLinker.Result link = BionicProtonLinker.link(context);
                                        if (!link.linked) {
                                            complete(callback, false, link.message);
                                            return;
                                        }

                                        progress(callback, "Creando prefijo Wine e instalando FEXCore y DXVK…");
                                        BionicPrefixInstaller.Result prefix = BionicPrefixInstaller.install(context);
                                        if (!prefix.activated) {
                                            complete(callback, false, prefix.message
                                                    + " Los paquetes se conservan; JUGAR sigue bloqueado.");
                                            return;
                                        }

                                        String stagedMessage = "Paquetes fijados extraídos y enlazados; prefijo Bionic preparado. "
                                                + imageFs.message + " " + link.message + " " + prefix.message
                                                + " La prueba Wine y la integración gráfica/audio aún no certifican el arranque.";
                                        if (callback != null) callback.onPackagesStaged(stagedMessage);
                                        progress(callback, "Prefijo y DLL activados. Ejecutando diagnóstico Wine…");
                                        BionicWineProbe.Result probe = BionicWineProbe.run(context);
                                        String diagnostic = probe.passed
                                                ? "La prueba wine --version respondió correctamente. "
                                                : "La prueba wine --version falló. ";
                                        complete(callback, false,
                                                "Runtime Bionic preparado parcialmente. "
                                                + imageFs.message + " " + link.message + " "
                                                + prefix.message + " " + diagnostic + probe.message
                                                + " Aún falta el lanzador completo, la integración de pantalla/entrada/audio, "
                                                + "la ruta de acceso al juego y una prueba real de The Evil Within 2. "
                                                + "JUGAR permanece deshabilitado.");
                                    }
                                });
                            }
                        });
                    }
                });
            }
        });
    }

    private static void progress(Callback callback, String message) {
        if (callback != null) callback.onProgress(message);
    }

    private static void complete(Callback callback, boolean success, String message) {
        if (callback != null) callback.onComplete(success, message);
    }
}
