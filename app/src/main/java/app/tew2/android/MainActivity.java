package app.tew2.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.documentfile.provider.DocumentFile;

public class MainActivity extends Activity {
    private static final int PICK_GAME_FOLDER = 4101;
    private static final int PICK_DRIVER_ZIP = 4102;
    private static final String PREFS = "tew2_settings";
    private Uri gameFolder;
    private java.io.File preparedGameDirectory;
    private Button playButton;
    private boolean validGameFolder;
    private boolean runtimePreparationStarted;
    private boolean runtimePackagesStaged;
    private String runtimeStatusMessage = "";
    private TextView folderName;
    private TextView folderDetails;
    private TextView gameBadge;
    private TextView gameMetadata;
    private TextView runtimeDetails;
    private ProgressBar preparationBar;
    private TextView preparationPercent;
    private TextView preparationStatus;
    private int preparationPercentValue = 2;
    private LinearLayout content;
    private Button homeTab;
    private Button settingsTab;
    private Button headerAction;
    private int gold = Color.rgb(151, 177, 198);
    private int background = Color.rgb(13, 17, 23);
    private int panel = Color.rgb(28, 36, 46);

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        );
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String saved = prefs.getString("game_folder", null);
        if (saved != null) gameFolder = Uri.parse(saved);
        buildShell();
        try { GameSettingsStore.save(this); } catch (Exception ignored) { }
        showHome();
        if (gameFolder != null) validateGameFolder();
    }

    private void buildShell() {
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setPadding(18, 20, 18, 12);
        try { shell.setBackgroundResource(R.drawable.launcher_background); }
        catch (Exception ignored) { shell.setBackgroundColor(background); }

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button settings = navButton("⚙");
        headerAction = settings;
        settings.setTextSize(22);
        settings.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        settings.setTextColor(0xFFE6D6B8);
        settings.setContentDescription("Abrir configuración");
        GradientDrawable settingsBg = new GradientDrawable();
        settingsBg.setColor(0x66303B50);
        settingsBg.setCornerRadius(dp(14));
        settingsBg.setStroke(1, 0xFF52617A);
        settings.setBackground(settingsBg);
        settings.setOnClickListener(v -> showSettings());
        LinearLayout.LayoutParams settingsLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        settingsLp.rightMargin = dp(8);
        header.addView(settings, settingsLp);
        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.setGravity(Gravity.CENTER);
        TextView title = text("THE EVIL WITHIN 2", 18, 0xFFF1F1F4, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setGravity(Gravity.CENTER);
        heading.addView(title, matchWrap());
        TextView subtitle = text("ANDROID · ARM64", 10, 0xFF9CA8B8, true);
        subtitle.setGravity(Gravity.CENTER);
        heading.addView(subtitle, matchWrap());
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));
        View spacer = new View(this);
        header.addView(spacer, new LinearLayout.LayoutParams(52, 1));
        shell.addView(header, new LinearLayout.LayoutParams(-1, 62));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        shell.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(shell);
    }

    private void showHome() {
        headerAction.setText("⚙");
        headerAction.setContentDescription("Abrir configuración");
        headerAction.setOnClickListener(v -> showSettings());
        content.removeAllViews();
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER);
        layout.setPadding(4, 8, 4, 8);

        LinearLayout artwork = card();
        artwork.setPadding(8, 8, 8, 8);
        artwork.setBackground(cardBorderBackground());
        FrameLayout coverFrame = new FrameLayout(this);
        ImageView cover = new ImageView(this);
        cover.setImageResource(R.drawable.tew2_cover);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        coverFrame.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        View topScrim = new View(this);
        GradientDrawable scrim = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xD9000000, 0x66000000, 0x00000000});
        topScrim.setBackground(scrim);
        coverFrame.addView(topScrim, new FrameLayout.LayoutParams(-1, dp(76), Gravity.TOP));
        gameBadge = text(validGameFolder ? "LISTO" : "SELECCIONA EL JUEGO", 10,
                validGameFolder ? 0xFFB9F0C9 : 0xFFFFD18A, true);
        gameBadge.setSingleLine(true);
        gameBadge.setPadding(12, 7, 12, 7);
        GradientDrawable badge = new GradientDrawable();
        badge.setColor(validGameFolder ? 0xE51D5138 : 0xE55B421F);
        badge.setCornerRadius(18);
        badge.setStroke(1, validGameFolder ? 0xFF65B985 : 0xFFB58A4B);
        gameBadge.setBackground(badge);
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(-2, -2,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        badgeLp.bottomMargin = 12;
        coverFrame.addView(gameBadge, badgeLp);
        artwork.addView(coverFrame, new LinearLayout.LayoutParams(-1, 0, 1f));
        layout.addView(artwork, new LinearLayout.LayoutParams(0, -1, 0.94f));

        LinearLayout launchPanel = card();
        launchPanel.setBackgroundColor(Color.TRANSPARENT);
        launchPanel.setGravity(Gravity.TOP);
        launchPanel.setPadding(dp(16), dp(20), dp(16), dp(16));
        // Clean launch panel: omit redundant title and folder instructions.

        View divider = new View(this);
        divider.setBackgroundColor(0xFF27324A);
        LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(-1, 1);
        dividerLp.bottomMargin = 10;
        launchPanel.addView(divider, dividerLp);

        TextView folderLabel = text("CARPETA DEL JUEGO", 10, 0xFF9BA9BC, true);
        folderLabel.setLetterSpacing(0.08f);
        launchPanel.addView(folderLabel, matchWrap());
        folderName = text(gameFolder == null ? "Ninguna carpeta seleccionada" : "Comprobando carpeta…",
                13, 0xFFFFC77A, true);
        folderName.setSingleLine(true);
        folderName.setEllipsize(TextUtils.TruncateAt.END);
        folderName.setPadding(0, 4, 0, 3);
        launchPanel.addView(folderName, matchWrap());
        folderDetails = text("", 1, Color.TRANSPARENT, false);
        folderDetails.setVisibility(View.GONE);
        gameMetadata = text("", 1, Color.TRANSPARENT, false);
        gameMetadata.setVisibility(View.GONE);

        Button choose = actionButton("▣  SELECCIONAR CARPETA");
        choose.setTextSize(12);
        choose.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        choose.setLetterSpacing(0f);
        choose.setSingleLine(true);
        choose.setEllipsize(TextUtils.TruncateAt.END);
        choose.setTextColor(0xFFE7EAF0);
        choose.setBackground(folderButtonBackground());
        choose.setOnClickListener(v -> chooseGameFolder());
        LinearLayout.LayoutParams chooseLp = new LinearLayout.LayoutParams(-1, dp(48));
        chooseLp.topMargin = dp(12);
        launchPanel.addView(choose, chooseLp);

        runtimeDetails = text("", 1, Color.TRANSPARENT, false);
        launchPanel.addView(runtimeDetails, new LinearLayout.LayoutParams(1, 1));

        playButton = actionButton("▶  INICIAR JUEGO");
        playButton.setTextSize(15);
        playButton.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        playButton.setLetterSpacing(0f);
        playButton.setSingleLine(true);
        playButton.setEllipsize(TextUtils.TruncateAt.END);
        playButton.setTextColor(0xFFFFE9B5);
        playButton.setBackground(buttonBackground());
        boolean canAttemptLaunch = preparedGameDirectory != null && preparedGameDirectory.isDirectory();
        playButton.setEnabled(canAttemptLaunch);
        playButton.setAlpha(canAttemptLaunch ? 1.0f : 0.45f);
        playButton.setOnClickListener(v -> {
            WinlatorTew2Launcher.Result launch =
                    WinlatorTew2Launcher.launch(this, preparedGameDirectory);
            if (!launch.started) {
                new AlertDialog.Builder(this).setMessage(launch.message)
                        .setPositiveButton("ACEPTAR", null).show();
            }
        });
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(-1, dp(60));
        playLp.topMargin = dp(12);
        launchPanel.addView(playButton, playLp);
        LinearLayout.LayoutParams panelLp = new LinearLayout.LayoutParams(0, -1, 1.06f);
        panelLp.leftMargin = dp(18);
        layout.addView(launchPanel, panelLp);
        content.addView(layout, new LinearLayout.LayoutParams(-1, -1));
    }

    private void showSettings() {
        content.removeAllViews();
        headerAction.setText("←");
        headerAction.setContentDescription("Volver al inicio");
        headerAction.setOnClickListener(v -> showHome());
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        LinearLayout settingsBody = new LinearLayout(this);
        settingsBody.setOrientation(LinearLayout.VERTICAL);
        settingsBody.setPadding(dp(4), dp(4), dp(4), dp(16));
        scroll.addView(settingsBody, new ScrollView.LayoutParams(-1, -2));
        LinearLayout shellContent = content;
        content = settingsBody;
        shellContent.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        addHeading("AJUSTES DEL JUEGO");
        addSetting("Calidad gráfica", "quality", new String[]{"Baja", "Media", "Alta"}, "Media");
        addSetting("Resolución", "resolution", new String[]{"540p", "720p", "900p", "1080p"}, "720p");
        addSetting("Escalador de resolución", "renderScale", new String[]{"60%", "70%", "80%", "90%", "100%"}, "100%");
        addSetting("Sensibilidad táctil de cámara", "touchCameraSensitivity", new String[]{"50%", "75%", "100%", "125%", "150%", "200%"}, "100%");
        addSetting("Límite de FPS", "fps", new String[]{"30 FPS", "45 FPS", "60 FPS", "Sin límite"}, "30 FPS");
        addSetting("V-Sync", "vsync", new String[]{"Desactivado", "Activado"}, "Desactivado");
        addSetting("Filtrado de texturas", "filter", new String[]{"Bilineal", "Trilineal", "Anisotrópico 4x", "Anisotrópico 8x", "Anisotrópico 16x"}, "Bilineal");
        addVulkanDriverSetting();
        TextView note = text("La resolución, el driver Vulkan y V-Sync se aplican al siguiente inicio. El escalador y los filtros avanzados quedan guardados; su aplicación real requiere conectar esos controles al renderizador.", 12, 0xFFAAAAAA, false);
        note.setPadding(8, 16, 8, 10);
        content.addView(note, matchWrap());
        content = shellContent;
    }


    private void addVulkanDriverSetting() {
        LinearLayout row = card();
        row.setOrientation(LinearLayout.VERTICAL);
        TextView name = text("Driver Vulkan", 14, Color.WHITE, true);
        row.addView(name, matchWrap());
        com.winlator.cmod.contents.AdrenotoolsManager manager =
                new com.winlator.cmod.contents.AdrenotoolsManager(this);
        java.util.ArrayList<String> options = manager.enumerateRendererDrivers();
        if (!options.contains("System")) options.add(0, "System");
        String selected = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString("vulkanDriver", "turnip27.0.0");
        if (!options.contains(selected)) selected = "System";
        Button value = smallButton(selected);
        final String[] choices = options.toArray(new String[0]);
        TextView driverDetails = text(describeVulkanDriver(selected), 12, 0xFFAAAAAA, false);
        value.setSingleLine(true);
        value.setEllipsize(TextUtils.TruncateAt.END);
        value.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Seleccionar driver Vulkan")
                .setItems(choices, (dialog, which) -> {
                    String choice = choices[which];
                    String details = describeVulkanDriver(choice);
                    if (!"System".equalsIgnoreCase(choice)
                            && details.startsWith("No se pudo verificar")) {
                        new AlertDialog.Builder(this).setMessage(details)
                                .setPositiveButton("ACEPTAR", null).show();
                        return;
                    }
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                            .putString("vulkanDriver", choice).apply();
                    value.setText(choice);
                    value.setSelected(true);
                    driverDetails.setText(details);
                    try { GameSettingsStore.save(this); }
                    catch (Exception error) {
                        new AlertDialog.Builder(this).setMessage(error.getMessage())
                                .setPositiveButton("ACEPTAR", null).show();
                    }
                }).setNegativeButton("Cancelar", null).show());
        row.addView(value, new LinearLayout.LayoutParams(-1, dp(46)));
        LinearLayout.LayoutParams detailLp = new LinearLayout.LayoutParams(-1, -2);
        detailLp.topMargin = dp(5);
        row.addView(driverDetails, detailLp);
        Button importButton = smallButton("＋  IMPORTAR DRIVER ZIP");
        importButton.setOnClickListener(v -> chooseDriverZip());
        LinearLayout.LayoutParams importLp = new LinearLayout.LayoutParams(-1, dp(44));
        importLp.topMargin = dp(8);
        row.addView(importButton, importLp);
        content.addView(row, matchWrap());
    }

    private String describeVulkanDriver(String driverId) {
        if (driverId == null || driverId.isEmpty() || "System".equalsIgnoreCase(driverId)) {
            String api = com.winlator.cmod.core.GPUInformation
                    .getStartupVulkanVersion("System", this, null);
            return "Driver del sistema · Vulkan " + api;
        }
        try {
            com.winlator.cmod.contents.AdrenotoolsManager manager =
                    new com.winlator.cmod.contents.AdrenotoolsManager(this);
            String library = manager.ensureDriverLibrary(driverId);
            if (library.isEmpty()) return "No se pudo verificar: paquete o biblioteca ausente (" + driverId + ").";
            java.io.File libraryFile = new java.io.File(manager.getDriverPath(driverId), library);
            String api = com.winlator.cmod.core.GPUInformation
                    .getStartupVulkanVersion(driverId, this, libraryFile);
            String name = manager.getDriverName(driverId);
            String version = manager.getDriverVersion(driverId);
            boolean metadataVersion = false;
            if (api == null || api.isEmpty() || "Unknown".equalsIgnoreCase(api)) {
                api = readDeclaredVulkanVersion(new java.io.File(manager.getDriverPath(driverId), "meta.json"));
                metadataVersion = api != null && !api.isEmpty();
            }
            if (api == null || api.isEmpty()) {
                return "No se pudo verificar la versión Vulkan de " + driverId + ".";
            }
            return (name.isEmpty() ? driverId : name) + " · " + version + " · Vulkan " + api
                    + (metadataVersion ? " (declarado en meta.json)" : " (detectado)");
        } catch (Exception error) {
            return "No se pudo verificar " + driverId + ": " + error.getMessage();
        }
    }

    private String readDeclaredVulkanVersion(java.io.File metaFile) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(metaFile)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > 65536) return null;
                out.write(buffer, 0, count);
            }
            org.json.JSONObject meta = new org.json.JSONObject(
                    new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
            String value = meta.optString("driverVersion", "").replace("Vulkan", "").trim();
            return value.matches("[0-9]+.[0-9]+.[0-9]+") ? value : null;
        } catch (Exception ignored) { return null; }
    }

    private void chooseDriverZip() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivityForResult(intent, PICK_DRIVER_ZIP);
    }

    private void addSetting(String label, String key, String[] choices, String defaultValue) {
        LinearLayout row = card();
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = text(label, 14, Color.WHITE, true);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        String selected = getSharedPreferences(PREFS, MODE_PRIVATE).getString(key, defaultValue);
        Button value = smallButton(selected);
        value.setSingleLine(true);
        value.setEllipsize(TextUtils.TruncateAt.END);
        value.setOnClickListener(v -> new AlertDialog.Builder(this)
            .setTitle(label)
            .setItems(choices, (dialog, which) -> {
                String choice = choices[which];
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(key, choice).apply();
                value.setText(choice);
                value.setSelected(true);
                try {
                    GameSettingsStore.save(this);
                } catch (Exception error) {
                    new AlertDialog.Builder(this)
                        .setMessage("El ajuste se guardó, pero no se pudo actualizar el perfil interno: " + error.getMessage())
                        .setPositiveButton("ACEPTAR", null).show();
                }
            }).setNegativeButton("Cancelar", null).show());
        value.setSingleLine(true);
        value.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(value, new LinearLayout.LayoutParams(dp(128), dp(44)));
        content.addView(row, matchWrap());
    }

    private void chooseGameFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, PICK_GAME_FOLDER);
    }

    private void validateGameFolder() {
        validGameFolder = false;
        if (gameFolder == null) return;
        DocumentFile root = DocumentFile.fromTreeUri(this, gameFolder);
        if (root == null || !root.isDirectory()) {
            updateFolder("No se puede abrir la carpeta", "Selecciona la carpeta principal de The Evil Within 2 (2017).");
            return;
        }
        GameIdentityValidator.Result identity = GameIdentityValidator.validate(root);
        if (identity.valid) {
            validGameFolder = true;
            updateFolder(root.getName(), "The Evil Within 2 (2017) reconocido. Juego exclusivo; no se aceptan otros títulos.");
            java.io.File installed = GameFolderInstaller.findInstalled(this);
            if (installed != null) {
                preparedGameDirectory = installed;
                if (playButton != null) {
                    playButton.setEnabled(true);
                    playButton.setAlpha(1.0f);
                }
                if (runtimeDetails != null) {
                    runtimeDetails.setText("The Evil Within 2 ya está instalado y validado en el contenedor.\nNo se volverá a copiar al abrir la app.");
                }
                return;
            }
            preparedGameDirectory = null;
            if (playButton != null) {
                playButton.setEnabled(false);
                playButton.setAlpha(0.45f);
            }
            startRuntimePreparation();
        } else {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove("game_folder").apply();
            gameFolder = null;
            updateFolder(root.getName(), "JUEGO RECHAZADO. Esta app solo acepta The Evil Within 2 (2017). " + identity.message);
            if (runtimeDetails != null) runtimeDetails.setText("Selecciona únicamente la carpeta original de The Evil Within 2 (2017).");
        }
    }


    private void startRuntimePreparation() {
        if (!validGameFolder || runtimePreparationStarted || gameFolder == null) return;
        runtimePreparationStarted = true;
        runtimePackagesStaged = false;
        runtimeStatusMessage = "";
        showPreparingScreen();
        RuntimePackageCoordinator.prepare(this, new RuntimePackageCoordinator.Callback() {
            @Override public void onProgress(String message) {
                runOnUiThread(() -> {
                    setPreparationProgress(message);
                });
            }

            @Override public void onPackagesStaged(String message) {
                runtimePackagesStaged = true;
                runtimeStatusMessage = message;
                runOnUiThread(() -> stageWinlatorImageFsAndCopyGame());
            }

            @Override public void onComplete(boolean success, String message) {
                runOnUiThread(() -> {
                    runtimeStatusMessage = message;
                    if (!runtimePackagesStaged) {
                        runtimePreparationStarted = false;
                        showHome();
                        new AlertDialog.Builder(MainActivity.this).setMessage(message)
                                .setPositiveButton("ACEPTAR", null).show();
                    }
                });
            }
        });
    }

    private void stageWinlatorImageFsAndCopyGame() {
        if (runtimeDetails != null) {
            setPreparationProgress("Preparando la base glibc oficial de Winlator-Ludashi…");
        }
        WinlatorImageFsBaseInstaller.install(this, new WinlatorImageFsBaseInstaller.Callback() {
            @Override public void onProgress(String message) {
                runOnUiThread(() -> {
                    if (runtimeDetails != null) {
                        setPreparationProgress(message);
                    }
                });
            }

            @Override public void onComplete(WinlatorImageFsBaseInstaller.Result imageFs) {
                runOnUiThread(() -> {
                    if (!imageFs.staged) {
                        runtimePreparationStarted = false;
                        String message = "No se pudo preparar ImageFS glibc. " + imageFs.message
                                + "\nNo se modificó el ImageFS existente y JUGAR permanece bloqueado.";
                        showHome();
                        new AlertDialog.Builder(MainActivity.this).setMessage(message)
                                .setPositiveButton("ACEPTAR", null).show();
                        return;
                    }
                    String imageStatus = imageFs.completeImageFs
                            ? "ImageFS versión 26 detectado."
                            : "Base glibc verificada; todavía falta completar la instalación de componentes Winlator.";
                    if (runtimeDetails != null) {
                        setPreparationProgress("Comprobando el destino del contenedor Winlator…");
                    }
                    installWinlatorProtonThenCheckGame(imageStatus);
                });
            }
        });
    }

    private void installWinlatorProtonThenCheckGame(String imageStatus) {
        if (runtimeDetails != null) {
            setPreparationProgress("Instalando Proton 11.0-7 ARM64EC en imagefs/opt…");
        }
        WinlatorProtonInstaller.install(this, new WinlatorProtonInstaller.Callback() {
            @Override public void onProgress(String message) {
                runOnUiThread(() -> {
                    if (runtimeDetails != null) {
                        setPreparationProgress(message);
                    }
                });
            }

            @Override public void onComplete(WinlatorProtonInstaller.Result proton) {
                runOnUiThread(() -> {
                    if (!proton.installed) {
                        runtimePreparationStarted = false;
                        String message = "No se pudo instalar el perfil Proton de Winlator. "
                                + proton.message + "\nNo se creó un contenedor y JUGAR sigue bloqueado.";
                        showHome();
                        new AlertDialog.Builder(MainActivity.this).setMessage(message)
                                .setPositiveButton("ACEPTAR", null).show();
                        return;
                    }

                    if (runtimeDetails != null) {
                        setPreparationProgress("Completando ImageFS sin borrar HOME ni Proton TEW2…");
                    }
                    WinlatorImageFsCompletionInstaller.complete(MainActivity.this,
                            new WinlatorImageFsCompletionInstaller.Callback() {
                        @Override public void onProgress(String progress) {
                            runOnUiThread(() -> {
                                if (runtimeDetails != null) {
                                    setPreparationProgress(progress);
                                }
                            });
                        }

                        @Override public void onComplete(WinlatorImageFsCompletionInstaller.Result imageFs) {
                            runOnUiThread(() -> {
                                if (!imageFs.complete) {
                                    runtimePreparationStarted = false;
                                    String message = imageFs.message
                                            + "\nNo se creará el contenedor ni se copiará el juego.";
                                    showHome();
                                    new AlertDialog.Builder(MainActivity.this).setMessage(message)
                                            .setPositiveButton("ACEPTAR", null).show();
                                    return;
                                }

                                if (runtimeDetails != null) {
                                    setPreparationProgress("Creando el contenedor fijo y preparando The Evil Within 2…");
                                }
                                GameFolderInstaller.install(MainActivity.this, gameFolder,
                                        new GameFolderInstaller.Callback() {
                                    @Override public void onProgress(String progress) {
                                        runOnUiThread(() -> {
                                            if (runtimeDetails != null) {
                                                setPreparationProgress(progress);
                                            }
                                        });
                                    }

                                    @Override public void onComplete(boolean ready, String copyMessage,
                                                                      java.io.File gameDirectory) {
                                        runOnUiThread(() -> {
                                            if (ready) {
                                                preparedGameDirectory = gameDirectory;
                                                if (playButton != null) {
                                                    // Allow the first real launch attempt after all static
                                                    // preparation checks pass; gameplay validation follows.
                                                    playButton.setEnabled(true);
                                                    playButton.setAlpha(1.0f);
                                                }
                                            }
                                            if (ready) {
                                                runtimePreparationStarted = false;
                                                showHome();
                                            } else {
                                                showHome();
                                            }
                                            if (!ready) {
                                                runtimePreparationStarted = false;
                                                new AlertDialog.Builder(MainActivity.this).setMessage(copyMessage)
                                                        .setPositiveButton("ACEPTAR", null).show();
                                            }
                                        });
                                    }
                                });
                            });
                        }
                    });
                });
            }
        });
    }

    private void showPreparingScreen() {
        preparationPercentValue = 2;
        content.removeAllViews();
        LinearLayout stage = new LinearLayout(this);
        stage.setGravity(Gravity.CENTER);
        stage.setOrientation(LinearLayout.VERTICAL);
        stage.setPadding(dp(28), dp(20), dp(28), dp(20));

        ProgressBar spinner = new ProgressBar(this);
        spinner.setIndeterminate(true);
        int size = dp(48);
        stage.addView(spinner, new LinearLayout.LayoutParams(size, size));

        TextView heading = text("PREPARANDO THE EVIL WITHIN 2", 15, 0xFFF1F1F4, true);
        heading.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams headingLp = matchWrap();
        headingLp.topMargin = dp(20);
        stage.addView(heading, headingLp);

        preparationStatus = text("Iniciando preparación…", 12, 0xFFB8C2D0, false);
        preparationStatus.setGravity(Gravity.CENTER);
        stage.addView(preparationStatus, matchWrap());

        preparationBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        preparationBar.setIndeterminate(false);
        preparationBar.setMax(100);
        preparationBar.setProgress(preparationPercentValue);
        preparationBar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFFE0B45C));
        preparationBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF344052));
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, dp(9));
        barLp.topMargin = dp(18);
        stage.addView(preparationBar, barLp);

        preparationPercent = text("2%", 13, 0xFFE6D6B8, true);
        preparationPercent.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams percentLp = matchWrap();
        percentLp.topMargin = dp(8);
        stage.addView(preparationPercent, percentLp);
        content.addView(stage, new LinearLayout.LayoutParams(-1, -1));
    }

    private void setPreparationProgress(String message) {
        if (preparationStatus == null) return;
        String safe = message == null ? "Preparando componentes…" : message;
        preparationStatus.setText(safe);
        String lower = safe.toLowerCase(java.util.Locale.ROOT);
        int target = preparationPercentValue;
        if (lower.contains("proton")) target = Math.max(target, 12);
        if (lower.contains("fexcore")) target = Math.max(target, 25);
        if (lower.contains("dxvk")) target = Math.max(target, 38);
        if (lower.contains("bionic") || lower.contains("imagefs")) target = Math.max(target, 48);
        if (lower.contains("glibc") || lower.contains("controladores") || lower.contains("runtime wine")) target = Math.max(target, 62);
        if (lower.contains("contenedor") || lower.contains("wine")) target = Math.max(target, 76);
        if (lower.contains("copiando tew2")) target = Math.max(target, 82);

        java.util.regex.Matcher progress = java.util.regex.Pattern
                .compile("([0-9]+(?:\\.[0-9]+)?)\\s*/\\s*([0-9]+(?:\\.[0-9]+)?)\\s*(MB|GB|KB)",
                        java.util.regex.Pattern.CASE_INSENSITIVE).matcher(safe);
        if (progress.find()) {
            try {
                double current = Double.parseDouble(progress.group(1));
                double total = Double.parseDouble(progress.group(2));
                if (total > 0) {
                    double fraction = Math.max(0d, Math.min(1d, current / total));
                    int start = lower.contains("copiando tew2") ? 82 : 12;
                    int finish = lower.contains("copiando tew2") ? 96 : 24;
                    target = Math.max(target, start + (int) Math.floor(fraction * (finish - start)));
                }
            } catch (Exception ignored) { }
        }
        preparationPercentValue = Math.min(97, Math.max(preparationPercentValue, target));
        if (preparationBar != null) preparationBar.setProgress(preparationPercentValue);
        if (preparationPercent != null) preparationPercent.setText(preparationPercentValue + "%");
    }

    private void updateFolder(String name, String details) {
        if (folderName != null) {
            folderName.setText(name);
            folderName.setTextColor(validGameFolder ? 0xFF9ED6B1 : 0xFFFFC77A);
        }
        if (folderDetails != null) folderDetails.setText(details);
        if (gameMetadata != null) {
            gameMetadata.setText(validGameFolder ? "TEW2.exe · VERIFICADO" : "TEW2.exe · PENDIENTE DE VERIFICACIÓN");
            gameMetadata.setTextColor(validGameFolder ? 0xFF9ED6B1 : 0xFF9BA9BC);
        }
        if (gameBadge != null) {
            gameBadge.setText(validGameFolder ? "LISTO" : "SELECCIONA EL JUEGO");
            GradientDrawable badge = new GradientDrawable();
            badge.setColor(validGameFolder ? 0xE51D5138 : 0xE55B421F);
            badge.setCornerRadius(18);
            badge.setStroke(1, validGameFolder ? 0xFF65B985 : 0xFFB58A4B);
            gameBadge.setBackground(badge);
            gameBadge.setTextColor(validGameFolder ? 0xFFB9F0C9 : 0xFFFFD18A);
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_GAME_FOLDER && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            getContentResolver().takePersistableUriPermission(uri, flags);
            gameFolder = uri;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("game_folder", uri.toString()).apply();
            showHome();
            validateGameFolder();
        }
        else if (requestCode == PICK_DRIVER_ZIP && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            Uri driverUri = data.getData();
            new Thread(() -> {
                com.winlator.cmod.contents.AdrenotoolsManager manager =
                        new com.winlator.cmod.contents.AdrenotoolsManager(MainActivity.this);
                String installedId = manager.installDriver(driverUri);
                runOnUiThread(() -> {
                    if (installedId == null || installedId.isEmpty()) {
                        new AlertDialog.Builder(MainActivity.this)
                                .setMessage("No se pudo importar el ZIP. Debe ser un paquete AdrenoTools válido con meta.json y su biblioteca Vulkan.")
                                .setPositiveButton("ACEPTAR", null).show();
                    } else {
                        String details = describeVulkanDriver(installedId);
                        if (details.startsWith("No se pudo verificar")) {
                            new AlertDialog.Builder(MainActivity.this)
                                    .setMessage("El paquete se extrajo, pero no se pudo validar su biblioteca Vulkan. No se seleccionó.\n\n" + details)
                                    .setPositiveButton("ACEPTAR", null).show();
                            return;
                        }
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                .putString("vulkanDriver", installedId).apply();
                        try { GameSettingsStore.save(MainActivity.this); } catch (Exception ignored) { }
                        showSettings();
                        new AlertDialog.Builder(MainActivity.this)
                                .setMessage("Driver instalado y validado: " + details
                                        + ". XServer de Winlator lo aplicará al próximo inicio.")
                                .setPositiveButton("ACEPTAR", null).show();
                    }
                });
            }).start();
        }
    }

    private void setTabState(boolean home) {
        homeTab.setTextColor(home ? gold : 0xFFAAAAAA);
        settingsTab.setTextColor(home ? 0xFFAAAAAA : gold);
    }

    private void addHeading(String value) {
        TextView heading = text(value, 18, 0xFFE6D6B8, true);
        heading.setPadding(4, 12, 4, 16);
        heading.setLetterSpacing(0.06f);
        content.addView(heading, matchWrap());
    }

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(16, 15, 16, 15);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(panel);
        bg.setCornerRadius(18);
        box.setBackground(bg);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.bottomMargin = 12;
        content.setClipToPadding(false);
        return box;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return view;
    }

    private Button navButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(12);
        button.setAllCaps(false);
        button.setBackgroundColor(Color.TRANSPARENT);
        button.setTextColor(0xFFAAAAAA);
        return button;
    }

    private Button actionButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(14);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        button.setLetterSpacing(0f);
        button.setAllCaps(false);
        button.setTextColor(gold);
        button.setMinHeight(58);
        button.setBackground(buttonBackground());
        button.setPadding(12, 8, 12, 8);
        return button;
    }

    private Button smallButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(12);
        button.setAllCaps(false);
        button.setTextColor(gold);
        button.setBackground(buttonBackground());
        return button;
    }

    private GradientDrawable panelBackground() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF0F1522);
        bg.setCornerRadius(18);
        bg.setStroke(1, 0xFF27324A);
        return bg;
    }

    private GradientDrawable cardBorderBackground() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF111827);
        bg.setCornerRadius(18);
        bg.setStroke(1, 0xFF52658A);
        return bg;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable folderButtonBackground() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF526B82);
        bg.setCornerRadius(14);
        bg.setStroke(1, 0xFF8298AA);
        return bg;
    }

    private GradientDrawable buttonBackground() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(88, 62, 25));
        bg.setCornerRadius(13);
        bg.setStroke(2, Color.rgb(225, 180, 82));
        return bg;
    }

    private LinearLayout.LayoutParams matchWrap() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = 10;
        return lp;
    }
}
