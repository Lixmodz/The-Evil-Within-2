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
    private static void setBindings(JSONObject element, String... values) throws Exception {
        JSONArray bindings = new JSONArray();
        for (String value : values) bindings.put(value);
        element.put("bindings", bindings);
    }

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

        // Winlator ControlElement supports customIconPath/customThumbPath.
        File skinDir = new File(context.getFilesDir(), "tew2-control-skins");
        if (!skinDir.isDirectory() && !skinDir.mkdirs()) {
            throw new Exception("No se pudo crear la carpeta privada de imágenes de controles.");
        }
        String[] skinNames = {"ic_btn_a.png", "ic_btn_b.png", "ic_btn_x.png",
                "ic_btn_y.png", "ic_btn_lb.png", "ic_btn_lt.png", "ic_btn_rb.png",
                "ic_btn_rt.png", "ic_btn_pause.png", "ic_dpad.png", "ic_stick_l3.png"};
        for (String skinName : skinNames) {
            File skinFile = new File(skinDir, skinName);
            if (!skinFile.isFile() || skinFile.length() == 0) {
                FileUtils.copy(context, "controls/" + skinName, skinFile);
            }
            if (!skinFile.isFile() || skinFile.length() == 0) {
                throw new Exception("No se pudo instalar la imagen táctil " + skinName);
            }
        }

        boolean leftMovementStick = false;
        boolean rightCameraStick = false;
        boolean nativeGamepadButtons = false;
        for (int i = elements.length() - 1; i >= 0; i--) {
            JSONObject element = elements.optJSONObject(i);
            if (element == null) continue;
            String type = element.optString("type", "");
            JSONArray bindings = element.optJSONArray("bindings");
            String text = element.optString("text", "").trim().toUpperCase(java.util.Locale.ROOT);

            if ("STICK".equals(type) || "DYNAMIC_STICK".equals(type)) {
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
                if (movementStick) {
                    setBindings(element, "GAMEPAD_LEFT_THUMB_UP", "GAMEPAD_LEFT_THUMB_RIGHT",
                            "GAMEPAD_LEFT_THUMB_DOWN", "GAMEPAD_LEFT_THUMB_LEFT");
                    leftMovementStick = true;
                    element.put("customIconPath", new File(skinDir, "ic_stick_l3.png").getAbsolutePath());
                } else if (mouseStick) {
                    setBindings(element, "GAMEPAD_RIGHT_THUMB_UP", "GAMEPAD_RIGHT_THUMB_RIGHT",
                            "GAMEPAD_RIGHT_THUMB_DOWN", "GAMEPAD_RIGHT_THUMB_LEFT");
                    rightCameraStick = true;
                    element.put("customIconPath", new File(skinDir, "ic_stick_l3.png").getAbsolutePath());
                }
            } else if ("D_PAD".equals(type)) {
                setBindings(element, "GAMEPAD_DPAD_UP", "GAMEPAD_DPAD_RIGHT",
                        "GAMEPAD_DPAD_DOWN", "GAMEPAD_DPAD_LEFT");
                element.put("customIconPath", new File(skinDir, "ic_dpad.png").getAbsolutePath());
            } else if ("BUTTON".equals(type)) {
                String binding = null;
                String skin = null;
                if ("A".equals(text)) { binding = "GAMEPAD_BUTTON_A"; skin = "ic_btn_a.png"; }
                else if ("B".equals(text)) { binding = "GAMEPAD_BUTTON_B"; skin = "ic_btn_b.png"; }
                else if ("X".equals(text)) { binding = "GAMEPAD_BUTTON_X"; skin = "ic_btn_x.png"; }
                else if ("Y".equals(text)) { binding = "GAMEPAD_BUTTON_Y"; skin = "ic_btn_y.png"; }
                else if ("L1".equals(text)) { binding = "GAMEPAD_BUTTON_L1"; skin = "ic_btn_lb.png"; }
                else if ("R1".equals(text)) { binding = "GAMEPAD_BUTTON_R1"; skin = "ic_btn_rb.png"; }
                else if ("L2".equals(text)) { binding = "GAMEPAD_BUTTON_L2"; skin = "ic_btn_lt.png"; }
                else if ("R2".equals(text)) { binding = "GAMEPAD_BUTTON_R2"; skin = "ic_btn_rt.png"; }
                else if (bindings != null && bindings.length() > 0
                        && "KEY_ESC".equals(bindings.optString(0, ""))) {
                    binding = "GAMEPAD_BUTTON_START";
                    skin = "ic_btn_pause.png";
                } else if (bindings != null && bindings.length() > 0
                        && "KEY_V".equals(bindings.optString(0, ""))) {
                    binding = "GAMEPAD_BUTTON_SELECT";
                } else if (bindings != null && bindings.length() > 0
                        && "KEY_SHIFT_L".equals(bindings.optString(0, ""))) {
                    binding = "GAMEPAD_BUTTON_L3";
                    skin = "ic_stick_l3.png";
                } else if (bindings != null && bindings.length() > 0
                        && "KEY_Y".equals(bindings.optString(0, ""))) {
                    binding = "GAMEPAD_BUTTON_R3";
                }
                if (binding != null) {
                    setBindings(element, binding);
                    nativeGamepadButtons = true;
                }
                if (skin != null) element.put("customIconPath", new File(skinDir, skin).getAbsolutePath());
            }
        }
        if (!leftMovementStick || !rightCameraStick || !nativeGamepadButtons) {
            throw new Exception("El perfil TEW2 no contiene sticks y botones XInput nativos.");
        }
        data.put("elements", elements);
        FileUtils.writeString(profileFile, data.toString());
        return target.id;
    }
}
