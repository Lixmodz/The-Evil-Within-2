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
        shell.setBackgroundColor(background);
        shell.setPadding(20, 16, 20, 10);

        TextView title = new TextView(this);
        title.setText("THE EVIL WITHIN 2");
        title.setTextColor(0xFFE5EDF5);
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        shell.addView(title, new LinearLayout.LayoutParams(-1, 54));

        TextView subtitle = new TextView(this);
        subtitle.setText("ANDROID  •  ARM64");
        subtitle.setTextColor(0xFFAAAAAA);
        subtitle.setTextSize(11);
        subtitle.setGravity(Gravity.CENTER);
        shell.addView(subtitle, new LinearLayout.LayoutParams(-1, 26));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(content);
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER);
        nav.setPadding(0, 8, 0, 0);
        homeTab = navButton("INICIO");
        settingsTab = navButton("CONFIGURACIÓN");
        nav.addView(homeTab, new LinearLayout.LayoutParams(0, 54, 1f));
        nav.addView(settingsTab, new LinearLayout.LayoutParams(0, 54, 1f));
        homeTab.setOnClickListener(v -> showHome());
        settingsTab.setOnClickListener(v -> showSettings());
        shell.addView(nav, new LinearLayout.LayoutParams(-1, 62));
        setContentView(shell);
    }

    private void showHome() {
        content.removeAllViews();
        setTabState(true);
        addHeading("Biblioteca");
        LinearLayout gameCard = card();
        TextView gameTitle = text("THE EVIL WITHIN 2", 18, gold, true);
        gameCard.addView(gameTitle);
        folderName = text(gameFolder == null ? "Ninguna carpeta seleccionada" : "Comprobando carpeta…", 14, Color.WHITE, true);
        folderName.setPadding(0, 12, 0, 5);
        gameCard.addView(folderName);
        folderDetails = text("Selecciona la carpeta principal donde está TEW2.exe.", 12, 0xFFB7B7B7, false);
        gameCard.addView(folderDetails);
        Button choose = actionButton("SELECCIONAR CARPETA DEL JUEGO");
        choose.setTextColor(0xFFE5EDF5);
        choose.setBackground(folderButtonBackground());
        choose.setGravity(Gravity.CENTER);
        choose.setOnClickListener(v -> chooseGameFolder());
        LinearLayout.LayoutParams chooseLp = new LinearLayout.LayoutParams(-2, 52);
        chooseLp.gravity = Gravity.START;
        chooseLp.topMargin = 14;
        gameCard.addView(choose, chooseLp);
        content.addView(gameCard, matchWrap());

        LinearLayout runtimeCard = card();
        runtimeDetails = text("Runtime fijo: Proton 11.0-7 ARM64EC · DXVK 2.6.1 · FEXCore\nSe preparará automáticamente al reconocer el juego.", 12, 0xFFB7B7B7, false);
        runtimeCard.addView(runtimeDetails);
        content.addView(runtimeCard, matchWrap());

        playButton = actionButton("▶  JUGAR");
        // The first real XServer launch is the test that validates Wine, Vulkan,
        // audio and controls together. Static preparation must not deadlock it.
        boolean canAttemptLaunch = preparedGameDirectory != null && preparedGameDirectory.isDirectory();
        playButton.setEnabled(canAttemptLaunch);
        playButton.setAlpha(canAttemptLaunch ? 1.0f : 0.45f);
        playButton.setOnClickListener(v -> {
            WinlatorTew2Launcher.Result launch =
                    WinlatorTew2Launcher.launch(this, preparedGameDirectory);
            if (!launch.started) {
                new AlertDialog.Builder(this).setMessage(launch.message)
                        .setPositiveButton("ACEPTAR", null).show();
            } else if (runtimeDetails != null) {
                runtimeDetails.setText(launch.message
                        + "\nEl inicio se envió a XServer; todavía falta validar gameplay real.");
            }
        });
        content.addView(playButton, matchWrap());
        TextView hint = text("JUGAR se habilita al completar la preparación estática. El primer inicio comprobará XServer, Wine, Vulkan, audio y controles en el dispositivo.", 11, 0xFF888888, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(8, 10, 8, 10);
        content.addView(hint, matchWrap());
    }

    private void showSettings() {
        content.removeAllViews();
        setTabState(false);
        addHeading("Configuración");
        addSetting("Calidad gráfica", "quality", new String[]{"Baja", "Media", "Alta", "Personalizada"}, "Media");
        addSetting("Resolución", "resolution", new String[]{"540p", "720p", "900p", "1080p"}, "720p");
        addSetting("Escalador de resolución", "renderScale", new String[]{"60%", "70%", "80%", "90%", "100%"}, "100%");
        addSetting("Sensibilidad táctil de cámara", "touchCameraSensitivity", new String[]{"50%", "75%", "100%", "125%", "150%", "200%"}, "100%");
        addSetting("Límite de FPS", "fps", new String[]{"30 FPS", "45 FPS", "60 FPS", "Sin límite"}, "30 FPS");
        addSetting("V-Sync", "vsync", new String[]{"Desactivado", "Activado"}, "Desactivado");
        addSetting("Filtrado de texturas", "filter", new String[]{"Bilineal", "Trilineal", "Anisotrópico 4x", "Anisotrópico 8x", "Anisotrópico 16x"}, "Bilineal");
        addSetting("Driver Vulkan", "vulkanDriver", new String[]{"Turnip 27.0.0-R3", "Driver del sistema"}, "Turnip 27.0.0-R3");
        TextView note = text("Los ajustes se guardan en el dispositivo. El escalador guarda el porcentaje elegido, pero todavía no modifica los píxeles renderizados: falta conectarlo al motor gráfico de Winlator y validar el resultado dentro del juego.", 12, 0xFFAAAAAA, false);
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
        bg.setColor(Color.rgb(48, 42, 28));
        bg.setCornerRadius(13);
        bg.setStroke(2, Color.rgb(190, 145, 48));
        return bg;
    }

    private LinearLayout.LayoutParams matchWrap() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = 10;
        return lp;
    }
}
