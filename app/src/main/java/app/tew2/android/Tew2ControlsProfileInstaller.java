package app.tew2.android;

import android.content.Context;

import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.inputcontrols.ControlsProfile;
import com.winlator.cmod.inputcontrols.InputControlsManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;

/** Creates a TEW2 touch-control profile with a left movement stick and no right mouse stick. */
public final class Tew2ControlsProfileInstaller {
    private static final String PROFILE_NAME = "The Evil Within 2";
    private Tew2ControlsProfileInstaller() {}

    public static int ensureProfile(Context context) throws Exception {
        InputControlsManager.getProfilesDir(context);
        File baseProfileFile = ControlsProfile.getProfileFile(context, 4);
        if (!baseProfileFile.isFile()) {
            FileUtils.copy(context, "inputcontrols/profiles/controls-4.icp", baseProfileFile);
            if (!baseProfileFile.isFile()) {
                throw new Exception("No se pudo preparar el perfil base PC Gamepad.");
            }
        }
        InputControlsManager manager = new InputControlsManager(context);
        ArrayList<ControlsProfile> profiles = manager.getProfiles();
        ControlsProfile target = null;
        for (ControlsProfile profile : profiles) {
            if (PROFILE_NAME.equals(profile.getName())) {
                target = profile;
                break;
            }
        }

        if (target == null) {
            ControlsProfile source = null;
            for (ControlsProfile profile : profiles) {
                if ("PC Gamepad".equals(profile.getName())) {
                    source = profile;
                    break;
                }
            }
            if (source == null) throw new Exception("No está disponible el perfil base PC Gamepad de Winlator.");
            target = manager.duplicateProfile(source);
            if (target == null) throw new Exception("No se pudo duplicar el perfil base de controles.");
            target.setName(PROFILE_NAME);
        }

        File profileFile = ControlsProfile.getProfileFile(context, target.id).getCanonicalFile();
        File profilesDir = InputControlsManager.getProfilesDir(context).getCanonicalFile();
        if (!profileFile.toPath().startsWith(profilesDir.toPath())
                || java.nio.file.Files.isSymbolicLink(profileFile.toPath())) {
            throw new Exception("La ruta del perfil táctil sale de la carpeta permitida o es un enlace simbólico.");
        }
        JSONObject data = new JSONObject(FileUtils.readString(profileFile));
        data.put("id", target.id);
        data.put("name", PROFILE_NAME);
        JSONArray elements = data.optJSONArray("elements");
        if (elements == null) throw new Exception("El perfil PC Gamepad no contiene controles.");

        boolean leftMovementStick = false;
        for (int i = elements.length() - 1; i >= 0; i--) {
            JSONObject element = elements.optJSONObject(i);
            if (element == null) continue;
            String type = element.optString("type", "");
            JSONArray bindings = element.optJSONArray("bindings");
            boolean mouseStick = false;
            boolean movementStick = false;
            if (bindings != null) {
                for (int j = 0; j < bindings.length(); j++) {
                    String binding = bindings.optString(j, "");
                    if (binding.startsWith("MOUSE_MOVE_")) mouseStick = true;
                    if ("KEY_W".equals(binding) || "KEY_A".equals(binding)
                            || "KEY_S".equals(binding) || "KEY_D".equals(binding)) {
                        movementStick = true;
                    }
                }
            }
            if (("STICK".equals(type) || "DYNAMIC_STICK".equals(type)) && mouseStick) {
                elements.remove(i);
            } else if (("STICK".equals(type) || "DYNAMIC_STICK".equals(type))
                    && movementStick) {
                leftMovementStick = true;
            }
        }
        if (!leftMovementStick) throw new Exception("El perfil no conserva el stick izquierdo W/A/S/D.");
        data.put("elements", elements);
        FileUtils.writeString(profileFile, data.toString());
        return target.id;
    }
}
