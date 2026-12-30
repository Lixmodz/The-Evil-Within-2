package app.tew2.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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
    private TextView runtimeDetails;
    private LinearLayout content;
    private Button homeTab;
    private Button settingsTab;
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
        shell.setPadding(18, 12, 18, 10);
        try { shell.setBackgroundResource(R.drawable.launcher_background); }
        catch (Exception ignored) { shell.setBackgroundColor(background); }

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button settings = navButton("⚙");
        settings.setTextSize(21);
        settings.setTextColor(0xFFE6D6B8);
        settings.setOnClickListener(v -> showSettings());
        header.addView(settings, new LinearLayout.LayoutParams(52, 48));
        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.setGravity(Gravity.CENTER);
        TextView title = text("THE EVIL WITHIN 2", 21, 0xFFF1F1F4, true);
        title.setGravity(Gravity.CENTER);
        heading.addView(title, matchWrap());
        TextView subtitle = text("ANDROID · ARM64", 10, 0xFF9CA8B8, true);
        subtitle.setGravity(Gravity.CENTER);
        heading.addView(subtitle, matchWrap());
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));
        View spacer = new View(this);
        header.addView(spacer, new LinearLayout.LayoutParams(52, 1));
        shell.addView(header, new LinearLayout.LayoutParams(-1, 58));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        shell.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(shell);
    }

    private void showHome() {
        content.removeAllViews();
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER);
        layout.setPadding(4, 8, 4, 8);

        LinearLayout artwork = card();
        artwork.setGravity(Gravity.CENTER);
        ImageView cover = new ImageView(this);
        cover.setImageResource(R.drawable.tew2_cover);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artwork.addView(cover, new LinearLayout.LayoutParams(-1, 0, 1f));
        TextView platform = text("THE EVIL WITHIN 2  ·  2017", 11, 0xFFE0D3BE, true);
        platform.setGravity(Gravity.CENTER);
        platform.setPadding(0, 10, 0, 2);
        artwork.addView(platform, matchWrap());
        TextView state = text(validGameFolder ? "JUEGO RECONOCIDO" : "SELECCIONA EL JUEGO", 10,
                validGameFolder ? 0xFF9ED6B1 : 0xFFC7B4A1, true);
        state.setGravity(Gravity.CENTER);
        artwork.addView(state, matchWrap());
        layout.addView(artwork, new LinearLayout.LayoutParams(0, -1, 0.92f));

        LinearLayout launchPanel = card();
        launchPanel.setGravity(Gravity.CENTER_VERTICAL);
        TextView panelTitle = text("Configuración de lanzamiento", 18, 0xFFF1F1F4, true);
        launchPanel.addView(panelTitle, matchWrap());
        TextView description = text("Selecciona la carpeta original del juego para preparar el inicio.", 12, 0xFFB7C0CC, false);
        description.setPadding(0, 6, 0, 12);
        launchPanel.addView(description, matchWrap());

        folderName = text(gameFolder == null ? "Ninguna carpeta seleccionada" : "Comprobando carpeta…", 13, Color.WHITE, true);
        folderName.setPadding(0, 6, 0, 4);
        launchPanel.addView(folderName, matchWrap());
        folderDetails = text("La carpeta debe contener TEW2.exe y los archivos originales de The Evil Within 2.", 11, 0xFFADB8C6, false);
        launchPanel.addView(folderDetails, matchWrap());

        Button choose = actionButton("SELECCIONAR CARPETA");
        choose.setTextColor(0xFFE7EAF0);
        choose.setBackground(folderButtonBackground());
        choose.setOnClickListener(v -> chooseGameFolder());
        LinearLayout.LayoutParams chooseLp = new LinearLayout.LayoutParams(-1, 48);
        chooseLp.topMargin = 12;
        launchPanel.addView(choose, chooseLp);

        runtimeDetails = text("", 1, Color.TRANSPARENT, false);
        launchPanel.addView(runtimeDetails, new LinearLayout.LayoutParams(1, 1));

        playButton = actionButton("INICIAR JUEGO");
        playButton.setTextSize(15);
        playButton.setTextColor(0xFFFFE9B5);
        playButton.setBackground(buttonBackground());
        boolean canAttemptLaunch = preparedGameDirectory != null && preparedGameDirectory.isDirectory();
        playButton.setEnabled(canAttemptLaunch);
        playButton.setAlpha(canAttemptLaunch ? 1.0f : 0.42f);
        playButton.setOnClickListener(v -> {
            WinlatorTew2Launcher.Result launch =
                    WinlatorTew2Launcher.launch(this, preparedGameDirectory);
            if (!launch.started) {
                new AlertDialog.Builder(this).setMessage(launch.message)
                        .setPositiveButton("ACEPTAR", null).show();
            }
        });
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(-1, 58);
        playLp.topMargin = 16;
        launchPanel.addView(playButton, playLp);
        layout.addView(launchPanel, new LinearLayout.LayoutParams(0, -1, 1.08f));
        content.addView(layout, new LinearLayout.LayoutParams(-1, -1));
    }

    private void showSettings() {
        content.removeAllViews();
        setTabState(false);
        addHeading("Configuración");
        addSetting("Calidad gráfica", "quality", new String[]{"Baja", "Media", "Alta"}, "Media");
        addSetting("Resolución", "resolution", new String[]{"540p", "720p", "900p", "1080p"}, "720p");
        addSetting("Escalador de resolución", "renderScale", new String[]{"60%", "70%", "80%", "90%", "100%"}, "100%");
        addSetting("Sensibilidad táctil de cámara", "touchCameraSensitivity", new String[]{"50%", "75%", "100%", "125%", "150%", "200%"}, "100%");
        addSetting("Límite de FPS", "fps", new String[]{"30 FPS", "45 FPS", "60 FPS", "Sin límite"}, "30 FPS");
        addSetting("V-Sync", "vsync", new String[]{"Desactivado", "Activado"}, "Desactivado");
        addSetting("Filtrado de texturas", "filter", new String[]{"Bilineal", "Trilineal", "Anisotrópico 4x", "Anisotrópico 8x", "Anisotrópico 16x"}, "Bilineal");
        addSetting("Driver Vulkan", "vulkanDriver", new String[]{"Turnip 27.0.0-R3", "Driver del sistema"}, "Turnip 27.0.0-R3");
        TextView note = text("La resolución, el driver Vulkan y V-Sync se aplican al siguiente inicio. El escalador y los filtros avanzados quedan guardados; su aplicación real requiere conectar esos controles al renderizador.", 12, 0xFFAAAAAA, false);
        note.setPadding(8, 16, 8, 10);
        content.addView(note, matchWrap());
    }

    private void addSetting(String label, String key, String[] choices, String defaultValue) {
        LinearLayout row = card();
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = text(label, 14, Color.WHITE, true);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        String selected = getSharedPreferences(PREFS, MODE_PRIVATE).getString(key, defaultValue);
        Button value = smallButton(selected);
        value.setOnClickListener(v -> new AlertDialog.Builder(this)
            .setTitle(label)
            .setItems(choices, (dialog, which) -> {
                String choice = choices[which];
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(key, choice).apply();
                value.setText(choice);
                try {
                    GameSettingsStore.save(this);
                } catch (Exception error) {
                    new AlertDialog.Builder(this)
                        .setMessage("El ajuste se guardó, pero no se pudo actualizar el perfil interno: " + error.getMessage())
                        .setPositiveButton("ACEPTAR", null).show();
                }
            }).setNegativeButton("Cancelar", null).show());
        row.addView(value, new LinearLayout.LayoutParams(-2, 48));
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
                    if (runtimeDetails != null) runtimeDetails.setText(message);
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
            runtimeDetails.setText(runtimeStatusMessage
                    + "\nPreparando la base glibc oficial de Winlator-Ludashi…");
        }
        WinlatorImageFsBaseInstaller.install(this, new WinlatorImageFsBaseInstaller.Callback() {
            @Override public void onProgress(String message) {
                runOnUiThread(() -> {
                    if (runtimeDetails != null) {
                        runtimeDetails.setText(runtimeStatusMessage + "\n" + message);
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
                        runtimeDetails.setText(runtimeStatusMessage + "\n" + imageStatus
                                + "\nComprobando el destino del contenedor Winlator…");
                    }
                    installWinlatorProtonThenCheckGame(imageStatus);
                });
            }
        });
    }

    private void installWinlatorProtonThenCheckGame(String imageStatus) {
        if (runtimeDetails != null) {
            runtimeDetails.setText(runtimeStatusMessage + "\n" + imageStatus
                    + "\nInstalando Proton 11.0-7 ARM64EC en imagefs/opt…");
        }
        WinlatorProtonInstaller.install(this, new WinlatorProtonInstaller.Callback() {
            @Override public void onProgress(String message) {
                runOnUiThread(() -> {
                    if (runtimeDetails != null) {
                        runtimeDetails.setText(runtimeStatusMessage + "\n"
                                + imageStatus + "\n" + message);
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
                        runtimeDetails.setText(runtimeStatusMessage + "\n" + imageStatus
                                + "\n" + proton.message
                                + "\nCompletando ImageFS sin borrar HOME ni Proton TEW2…");
                    }
                    WinlatorImageFsCompletionInstaller.complete(MainActivity.this,
                            new WinlatorImageFsCompletionInstaller.Callback() {
                        @Override public void onProgress(String progress) {
                            runOnUiThread(() -> {
                                if (runtimeDetails != null) {
                                    runtimeDetails.setText(runtimeStatusMessage + "\n"
                                            + imageStatus + "\n" + proton.message
                                            + "\n" + progress);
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
                                    runtimeDetails.setText(runtimeStatusMessage + "\n" + imageStatus
                                            + "\n" + proton.message + "\n" + imageFs.message
                                            + "\nCreando el contenedor fijo y preparando The Evil Within 2…");
                                }
                                GameFolderInstaller.install(MainActivity.this, gameFolder,
                                        new GameFolderInstaller.Callback() {
                                    @Override public void onProgress(String progress) {
                                        runOnUiThread(() -> {
                                            if (runtimeDetails != null) {
                                                runtimeDetails.setText(runtimeStatusMessage + "\n"
                                                        + imageStatus + "\n" + proton.message
                                                        + "\n" + imageFs.message + "\n" + progress);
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
        content.removeAllViews();
        LinearLayout stage = new LinearLayout(this);
        stage.setGravity(Gravity.CENTER);
        stage.setOrientation(LinearLayout.VERTICAL);
        ProgressBar spinner = new ProgressBar(this);
        spinner.setIndeterminate(true);
        int size = (int) (54 * getResources().getDisplayMetrics().density);
        stage.addView(spinner, new LinearLayout.LayoutParams(size, size));
        content.addView(stage, new LinearLayout.LayoutParams(-1, -1));
    }

    private void updateFolder(String name, String details) {
        if (folderName != null) folderName.setText(name);
        if (folderDetails != null) folderDetails.setText(details);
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
    }

    private void setTabState(boolean home) {
        homeTab.setTextColor(home ? gold : 0xFFAAAAAA);
        settingsTab.setTextColor(home ? 0xFFAAAAAA : gold);
    }

    private void addHeading(String value) {
        TextView heading = text(value, 20, Color.WHITE, true);
        heading.setPadding(4, 18, 4, 12);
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
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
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
