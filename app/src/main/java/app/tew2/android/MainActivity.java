package app.tew2.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ActivityManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.content.pm.PackageManager;
import android.os.Build;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.documentfile.provider.DocumentFile;

public class MainActivity extends Activity {
    private static boolean NATIVE_VULKAN_AVAILABLE = false;
    static { try { System.loadLibrary("tew2vulkan"); NATIVE_VULKAN_AVAILABLE = true; } catch (Throwable ignored) { NATIVE_VULKAN_AVAILABLE = false; } }
    private static native String getVulkanReport();
    private static final int PICK_GAME_FOLDER = 4101;
    private static final String PREFS = "tew2_settings";
    private TextView folderStatus;
    private TextView structureStatus;
    private TextView runtimeStatus;
    private TextView driverStatus;
    private TextView deviceStatus;
    private Uri gameFolder;
    private boolean validGameFolder = false;
    private boolean runtimeInstalling = false;
    private long lastButtonActionMs = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        );

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String savedUri = prefs.getString("game_folder", null);
        if (savedUri != null) gameFolder = Uri.parse(savedUri);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(28, 22, 28, 22);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(0xFF101114);

        TextView title = new TextView(this);
        title.setText("THE EVIL WITHIN 2");
        title.setTextColor(0xFFE5B94B);
        title.setTextSize(26);
        title.setGravity(Gravity.CENTER);
        root.addView(title, new LinearLayout.LayoutParams(-1, 64));

        TextView subtitle = new TextView(this);
        subtitle.setText("ANDROID COMPATIBILITY PROJECT  •  ARM64");
        subtitle.setTextColor(0xFFB7B7B7);
        subtitle.setTextSize(12);
        subtitle.setGravity(Gravity.CENTER);
        root.addView(subtitle, new LinearLayout.LayoutParams(-1, 34));

        folderStatus = addStatus(root, "Carpeta del juego: " +
            (gameFolder == null ? "No seleccionada" : "Guardada; comprobando..."));
        structureStatus = addStatus(root, "Estructura: pendiente de comprobar");
        runtimeStatus = addStatus(root, "Entorno: runtime todavía no integrado");
        driverStatus = addStatus(root, "Driver Vulkan: controlador del sistema (Turnip no instalado)");
        deviceStatus = addStatus(root, "Dispositivo: diagnóstico pendiente");

        Button diagnosticButton = addButton(root, "DIAGNÓSTICO DEL DISPOSITIVO");
        diagnosticButton.setOnClickListener(v -> performButtonAction(() -> runDeviceDiagnostic()));

        Button importButton = addButton(root, "IMPORTAR CARPETA DEL JUEGO");
        importButton.setOnClickListener(v -> performButtonAction(() -> chooseGameFolder()));

        Button checkButton = addButton(root, "COMPROBAR ARCHIVOS");
        checkButton.setOnClickListener(v -> performButtonAction(() -> validateGameFolder()));

        Button prepareButton = addButton(root, "PREPARAR ENTORNO");
        prepareButton.setOnClickListener(v -> performButtonAction(() -> prepareRuntime()));

        Button driverButton = addButton(root, "DRIVER VULKAN");
        driverButton.setOnClickListener(v -> performButtonAction(() -> showDriverOptions()));

        Button playButton = addButton(root, "JUGAR");
        playButton.setEnabled(false);
        playButton.setAlpha(0.45f);

        TextView note = new TextView(this);
        note.setText("Turnip V32 puede instalarse y validarse, pero no se marcará como activo hasta conectar AdrenoTools al cargador Vulkan. JUGAR seguirá bloqueado hasta integrar y probar el runtime completo.");
        note.setTextColor(0xFF9A9A9A);
        note.setTextSize(12);
        note.setGravity(Gravity.CENTER);
        note.setPadding(12, 18, 12, 0);
        root.addView(note, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);

        runDeviceDiagnostic();
        if (gameFolder != null) validateGameFolder();
    }


    private void prepareRuntime() {
        if (runtimeInstalling) return;
        runtimeInstalling = true;
        runtimeStatus.setText("Preparando runtime: comprobando almacenamiento y descargando componentes oficiales…");
        RuntimeBootstrap.install(this, new RuntimeBootstrap.Listener() {
            @Override
            public void onProgress(String message) {
                runOnUiThread(() -> runtimeStatus.setText(message));
            }

            @Override
            public void onComplete(RuntimeBootstrap.Result result) {
                if (!result.installed) {
                    runOnUiThread(() -> {
                        runtimeInstalling = false;
                        runtimeStatus.setText(result.message
                            + "\nBox64: sin validar"
                            + "\nFEXCore: no descargado porque el runtime base falló"
                            + "\nWine y DXVK: pendientes");
                    });
                    return;
                }
                runOnUiThread(() -> runtimeStatus.setText(result.message
                    + "\nBox64: " + (result.box64LaunchTest ? "prueba de arranque superada" : "sin validar")
                    + "\nPreparando paquete FEXCore…"));
                FexCoreInstaller.install(MainActivity.this, new FexCoreInstaller.Callback() {
                    @Override
                    public void onProgress(String message) {
                        runOnUiThread(() -> runtimeStatus.setText(message));
                    }

                    @Override
                    public void onComplete(FexCoreInstaller.Result fexResult) {
                        runOnUiThread(() -> runtimeStatus.setText(result.message
                            + "\nBox64: " + (result.box64LaunchTest ? "prueba de arranque superada" : "sin validar")
                            + "\n" + fexResult.message
                            + "\nPreparando Proton 11.0-3 ARM64EC…"));
                        if (!fexResult.staged) {
                            runOnUiThread(() -> {
                                runtimeInstalling = false;
                                runtimeStatus.setText(result.message
                                    + "\nBox64: " + (result.box64LaunchTest ? "prueba de arranque superada" : "sin validar")
                                    + "\n" + fexResult.message
                                    + "\nProton: no preparado");
                            });
                            return;
                        }
                        ProtonInstaller.install(MainActivity.this, new ProtonInstaller.Callback() {
                            @Override
                            public void onProgress(String message) {
                                runOnUiThread(() -> runtimeStatus.setText("Proton 11.0-3 ARM64EC: " + message));
                            }

                            @Override
                            public void onComplete(ProtonInstaller.Result protonResult) {
                                runOnUiThread(() -> {
                                    runtimeInstalling = false;
                                    runtimeStatus.setText(result.message
                                        + "\nBox64: " + (result.box64LaunchTest ? "prueba de arranque superada" : "sin validar")
                                        + "\n" + fexResult.message
                                        + "\n" + protonResult.message
                                        + "\nDXVK 2.6.1: pendiente de integración al prefijo");
                                });
                            }
                        });
                    }
                });
            }
        });
    }


    private void showDriverOptions() {
        String[] options = {"Controlador del sistema", "Descargar Turnip V32 (Adreno 830)"};
        new AlertDialog.Builder(this)
            .setTitle("DRIVER VULKAN")
            .setItems(options, (dialog, which) -> {
                if (which == 0) {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString("vulkan_driver", "system").apply();
                    driverStatus.setText("Driver Vulkan: Sistema seleccionado. Se usará el controlador Adreno 830 de Android.");
                } else {
                    driverStatus.setText("Driver Vulkan: descargando y verificando Turnip V32…");
                    DriverPackageInstaller.installTurnipV32(this, new DriverPackageInstaller.Callback() {
                        @Override public void onProgress(String message) {
                            runOnUiThread(() -> driverStatus.setText("Driver Vulkan: " + message));
                        }
                        @Override public void onComplete(boolean success, String message) {
                            runOnUiThread(() -> {
                                if (success) {
                                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                        .putString("vulkan_driver", "turnip-v32-pending").apply();
                                }
                                driverStatus.setText("Driver Vulkan: " + message);
                            });
                        }
                    });
                }
            })
            .setNegativeButton("Cerrar", null)
            .show();
    }

    private void runDeviceDiagnostic() {
        String[] abis = Build.SUPPORTED_ABIS;
        StringBuilder abiText = new StringBuilder();
        if (abis != null) {
            for (int i = 0; i < abis.length; i++) {
                if (i > 0) abiText.append(", ");
                abiText.append(abis[i]);
            }
        }

        ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        if (manager != null) manager.getMemoryInfo(memory);
        long totalRamGb = memory.totalMem / (1024L * 1024L * 1024L);

        PackageManager pm = getPackageManager();
        boolean vulkanLevel = pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL);
        boolean vulkanVersion = pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION);

        String nativeReport = "Prueba Vulkan nativa: no disponible";
        if (NATIVE_VULKAN_AVAILABLE) {
            try { nativeReport = getVulkanReport(); }
            catch (Throwable error) { nativeReport = "Error Vulkan: " + error.getClass().getSimpleName(); }
        }
        String report = "Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
            + "\nABI: " + abiText
            + "\nRAM detectada: " + totalRamGb + " GB"
            + "\nVulkan declarado por Android: " + ((vulkanLevel || vulkanVersion) ? "Sí" : "No detectado")
            + "\n" + nativeReport
            + "\nBox64/Wine/DXVK: todavía no integrados";
        deviceStatus.setText(report);
    }

    private TextView addStatus(LinearLayout root, String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(0xFFE0E0E0);
        view.setTextSize(14);
        view.setPadding(8, 10, 8, 10);
        root.addView(view, new LinearLayout.LayoutParams(-1, -2));
        return view;
    }

    private Button addButton(LinearLayout root, String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextColor(Color.rgb(255, 214, 107));
        button.setAllCaps(false);
        button.setTextSize(13);
        button.setGravity(Gravity.CENTER);
        button.setIncludeFontPadding(true);
        button.setSingleLine(false);
        button.setMaxLines(2);
        button.setMinHeight(72);
        button.setMinimumHeight(72);
        button.setClickable(true);
        button.setFocusable(true);
        button.setMinWidth(0);
        button.setPadding(16, 14, 16, 14);
        button.setBackground(createButtonBackground());
        button.setStateListAnimator(null);
        button.setElevation(2f);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, 9, 0, 9);
        root.addView(button, params);
        return button;
    }

    private void performButtonAction(Runnable action) {
        long now = SystemClock.uptimeMillis();
        if (now - lastButtonActionMs < 450L) return;
        lastButtonActionMs = now;
        action.run();
    }

    private GradientDrawable createButtonBackground() {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setColor(Color.rgb(39, 35, 25));
        shape.setCornerRadius(14f);
        shape.setStroke(2, Color.rgb(204, 158, 58));
        return shape;
    }

    private void chooseGameFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, PICK_GAME_FOLDER);
    }

    private void validateGameFolder() {
        validGameFolder = false;
        if (gameFolder == null) {
            folderStatus.setText("Carpeta del juego: No seleccionada");
            structureStatus.setText("Estructura: selecciona la carpeta principal");
            return;
        }

        DocumentFile root = DocumentFile.fromTreeUri(this, gameFolder);
        if (root == null || !root.isDirectory()) {
            folderStatus.setText("Carpeta del juego: No se puede abrir");
            structureStatus.setText("Estructura: acceso no disponible; vuelve a importar la carpeta");
            return;
        }

        DocumentFile exe = root.findFile("TEW2.exe");
        DocumentFile base = root.findFile("base");
        boolean hasExe = exe != null && exe.isFile();
        boolean hasBase = base != null && base.isDirectory();
        boolean hasPackage = false;

        if (hasBase) {
            for (DocumentFile item : base.listFiles()) {
                if (item.isFile() && item.getName() != null && item.getName().toLowerCase().endsWith(".pkr")) {
                    hasPackage = true;
                    break;
                }
            }
        }

        folderStatus.setText("Carpeta del juego: " + root.getName());
        if (hasExe && hasBase && hasPackage) {
            validGameFolder = true;
            structureStatus.setText("Estructura: reconocida (TEW2.exe + base + paquetes PKR)");
        } else {
            String missing = "";
            if (!hasExe) missing += " TEW2.exe";
            if (!hasBase) missing += " base/";
            if (hasBase && !hasPackage) missing += " archivos .pkr";
            structureStatus.setText("Estructura incompleta. Falta:" + missing);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_GAME_FOLDER && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                final int flags = data.getFlags() &
                    (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                getContentResolver().takePersistableUriPermission(uri, flags);
                gameFolder = uri;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString("game_folder", uri.toString()).apply();
                validateGameFolder();
            }
        }
    }
}
