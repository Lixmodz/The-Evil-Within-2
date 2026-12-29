package app.tew2.android;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private static final int PICK_GAME_FOLDER = 4101;
    private static final String PREFS = "tew2_settings";
    private TextView folderStatus;
    private TextView runtimeStatus;
    private Uri gameFolder;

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
            (gameFolder == null ? "No seleccionada" : "Seleccionada"));
        runtimeStatus = addStatus(root, "Entorno: pendiente de integración");

        Button importButton = addButton(root, "IMPORTAR CARPETA DEL JUEGO");
        importButton.setOnClickListener(v -> chooseGameFolder());

        Button prepareButton = addButton(root, "PREPARAR ENTORNO");
        prepareButton.setOnClickListener(v -> {
            runtimeStatus.setText("Entorno: aún no integrado. No se han modificado tus archivos.");
        });

        Button playButton = addButton(root, "JUGAR");
        playButton.setEnabled(false);
        playButton.setAlpha(0.45f);
        playButton.setOnClickListener(v -> { });

        TextView note = new TextView(this);
        note.setText("JUGAR se habilitará cuando el runtime de compatibilidad esté integrado y probado. Esta primera versión solo importa la carpeta y prepara la interfaz.");
        note.setTextColor(0xFF9A9A9A);
        note.setTextSize(12);
        note.setGravity(Gravity.CENTER);
        note.setPadding(12, 18, 12, 0);
        root.addView(note, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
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
        button.setTextColor(0xFFFFD66B);
        button.setAllCaps(false);
        root.addView(button, new LinearLayout.LayoutParams(-1, 58));
        return button;
    }

    private void chooseGameFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, PICK_GAME_FOLDER);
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
                folderStatus.setText("Carpeta del juego: Seleccionada");
            }
        }
    }
}
