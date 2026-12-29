package app.tew2.android;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;

/**
 * Transparent touch surface intended to be layered over the unobstructed game-camera area.
 * Add it to the XServer display overlay below the control-button layer and outside the
 * left movement-stick bounds. It emits relative deltas only through the supplied sink.
 */
public final class CameraTouchView extends View {
    private final TouchCameraInput cameraInput;

    public CameraTouchView(Context context,
                           TouchCameraInput.RelativeMouseSink sink,
                           int sensitivityPercent) {
        super(context);
        if (sink == null) throw new IllegalArgumentException("sink no puede ser null");
        cameraInput = new TouchCameraInput(context, sink, sensitivityPercent);
        setBackgroundColor(0x00000000);
        setClickable(true);
        setFocusable(false);
        setContentDescription("Zona táctil para mover la cámara");
    }

    public void setSensitivityPercent(int value) {
        cameraInput.setSensitivityPercent(value);
    }

    public int getSensitivityPercent() {
        return cameraInput.getSensitivityPercent();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return cameraInput.onTouchEvent(event);
    }

    @Override
    protected void onDetachedFromWindow() {
        cameraInput.cancel();
        super.onDetachedFromWindow();
    }
}
