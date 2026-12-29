package app.tew2.android;

import android.content.Context;

/**
 * Stages the pinned runtime packages in a deterministic order.
 * A successful package download or Wine --version probe is NOT a ready game.
 * The callback's success flag stays false until prefix setup, component
 * activation and a real game launch have been implemented and validated.
 */
public final class RuntimePackageCoordinator {
    public interface Callback {
        void onProgress(String message);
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
                progress(callback, "Proton preparado. Continuando con FEXCore…");
                FexCoreInstaller.install(context, new FexCoreInstaller.Callback() {
                    @Override public void onProgress(String message) {
                        progress(callback, message);
                    }

                    @Override public void onComplete(FexCoreInstaller.Result fex) {
                        if (!fex.staged) {
                            complete(callback, false, fex.message);
                            return;
                        }
                        progress(callback, "FEXCore preparado. Continuando con DXVK…");
                        DxvkInstaller.install(context, new DxvkInstaller.Callback() {
                            @Override public void onProgress(String message) {
                                progress(callback, message);
                            }

                            @Override public void onComplete(DxvkInstaller.Result dxvk) {
                                if (!dxvk.staged) {
                                    complete(callback, false, dxvk.message);
                                    return;
                                }
                                progress(callback, "Paquetes preparados. Descargando e instalando ImageFS Bionic aislado…");
                                BionicImageFsInstaller.install(context, new BionicImageFsInstaller.Callback() {
                                    @Override public void onProgress(String message) {
                                        progress(callback, message);
                                    }

                                    @Override public void onComplete(BionicImageFsInstaller.Result imageFs) {
                                        if (!imageFs.staged) {
                                            complete(callback, false, imageFs.message);
                                            return;
                                        }
                                        progress(callback, "ImageFS Bionic preparada. Enlazando Proton dentro de opt/…");
                                        BionicProtonLinker.Result link = BionicProtonLinker.link(context);
                                        if (!link.linked) {
                                            complete(callback, false, link.message + " Los paquetes descargados se conservan; falta resolver el enlace antes de continuar.");
                                            return;
                                        }
                                        progress(callback, "Enlace Proton listo. Comprobando si Android puede iniciar Wine mediante linker64…");
                                        BionicWineProbe.Result probe = BionicWineProbe.run(context);
                                        String status = probe.passed
                                                ? "PRUEBA WINE SUPERADA (solo diagnóstico). "
                                                : "PRUEBA WINE FALLIDA. ";
                                        complete(callback, false,
                                            status + "Proton 11.0-3, FEXCore 2611 y DXVK 2.6.1 están descargados/preparados. " +
                                            imageFs.message + " " + link.message + " " + probe.message +
                                            " La preparación del juego NO está terminada: faltan los componentes Bionic autorizados, crear e inicializar el prefijo, activar FEX/DXVK y validar el arranque real de The Evil Within 2. JUGAR debe permanecer deshabilitado.");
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
