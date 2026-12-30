package app.tew2.android;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Persists the launcher's graphics profile in a stable JSON format.
 * The runtime can consume this file once its graphics options are wired.
 */
public final class GameSettingsStore {
    private static final String PREFS = "tew2_settings";
    private GameSettingsStore() {}

    public static File save(Context context) throws Exception {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        JSONObject json = new JSONObject();
        json.put("schemaVersion", 1);
        json.put("gameId", "the-evil-within-2");
        json.put("graphicsQuality", prefs.getString("quality", "Media"));
        json.put("resolution", prefs.getString("resolution", "720p"));
        String renderScale = prefs.getString("renderScale", "100%");
        int renderScalePercent = 100;
        try {
            renderScalePercent = Integer.parseInt(renderScale.replace("%", "").trim());
        } catch (NumberFormatException ignored) { }
        renderScalePercent = Math.max(50, Math.min(100, renderScalePercent));
        json.put("renderScalePercent", renderScalePercent);
        String touchSensitivity = prefs.getString("touchCameraSensitivity", "100%");
        int touchCameraSensitivityPercent = 100;
        try {
            touchCameraSensitivityPercent = Integer.parseInt(touchSensitivity.replace("%", "").trim());
        } catch (NumberFormatException ignored) { }
        touchCameraSensitivityPercent = Math.max(25, Math.min(300, touchCameraSensitivityPercent));
        json.put("touchCameraSensitivityPercent", touchCameraSensitivityPercent);
        json.put("fpsLimit", prefs.getString("fps", "30 FPS"));
        json.put("showFpsOverlay", prefs.getBoolean("show_fps", false));
        json.put("vSync", "Activado".equals(prefs.getString("vsync", "Desactivado")));
        json.put("textureFiltering", prefs.getString("filter", "Bilineal"));
        json.put("vulkanDriver", prefs.getString("vulkanDriver", "turnip27.0.0"));
        json.put("runtimeProfile", new JSONObject()
                .put("proton", "11.0-7-arm64ec")
                .put("dxvk", "2.6-2-gplasync")
                .put("fexcore", "2611-ae495b971")
                .put("mutable", false));

        File directory = new File(context.getFilesDir(), "config");
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new Exception("No se pudo crear el directorio de configuración.");
        }
        File destination = new File(directory, "game-settings.json");
        File temporary = new File(directory, "game-settings.json.tmp");
        byte[] bytes = json.toString(2).getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream out = new FileOutputStream(temporary)) {
            out.write(bytes);
            out.getFD().sync();
        }
        if (destination.exists() && !destination.delete()) {
            temporary.delete();
            throw new Exception("No se pudo reemplazar la configuración anterior.");
        }
        if (!temporary.renameTo(destination)) {
            temporary.delete();
            throw new Exception("No se pudo guardar la configuración.");
        }
        return destination;
    }
}
