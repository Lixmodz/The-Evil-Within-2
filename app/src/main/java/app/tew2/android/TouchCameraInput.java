package app.tew2.android;

import android.content.Context;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

/**
 * Maps a drag that starts inside a dedicated camera surface to relative mouse deltas.
 * Attach only to the unobstructed camera-touch region, never to the whole display.
 */
public final class TouchCameraInput {
    public interface RelativeMouseSink {
        void onRelativeMove(int deltaX, int deltaY);
        default void onTap() { }
        default void onGestureEnd() { }
    }

    private final RelativeMouseSink sink;
    private final float touchSlop;
    private int sensitivityPercent;
    private int activePointerId = MotionEvent.INVALID_POINTER_ID;
    private float lastX;
    private float lastY;
    private float pendingX;
    private float pendingY;
    private float fractionalX;
    private float fractionalY;
    private boolean active;
    private boolean dragging;

    public TouchCameraInput(Context context, RelativeMouseSink sink, int sensitivityPercent) {
        if (context == null) throw new IllegalArgumentException("context no puede ser null");
        if (sink == null) throw new IllegalArgumentException("sink no puede ser null");
        this.sink = sink;
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setSensitivityPercent(sensitivityPercent);
    }

    public void setSensitivityPercent(int value) {
        sensitivityPercent = Math.max(25, Math.min(300, value));
    }

    public int getSensitivityPercent() {
        return sensitivityPercent;
    }

    /** Consume only events delivered to the camera region, never the control overlay. */
    public boolean onTouchEvent(MotionEvent event) {
        if (event == null) return false;
        final int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                int index = event.getActionIndex();
                activePointerId = event.getPointerId(index);
                lastX = event.getX(index);
                lastY = event.getY(index);
                pendingX = pendingY = 0f;
                fractionalX = fractionalY = 0f;
                dragging = false;
                active = true;
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                return active;
            case MotionEvent.ACTION_MOVE: {
                if (!active) return false;
                int index = event.findPointerIndex(activePointerId);
                if (index < 0) {
                    finishGesture(false);
                    return true;
                }
                float x = event.getX(index);
                float y = event.getY(index);
                pendingX += x - lastX;
                pendingY += y - lastY;
                lastX = x;
                lastY = y;
                if (!dragging && Math.hypot(pendingX, pendingY) >= touchSlop) dragging = true;
                if (dragging) {
                    dispatchRelative(pendingX, pendingY);
                    pendingX = pendingY = 0f;
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                int index = event.getActionIndex();
                if (active && event.getPointerId(index) == activePointerId) finishGesture(false);
                return active;
            }
            case MotionEvent.ACTION_UP:
                if (active) finishGesture(true);
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (active) finishGesture(false);
                return true;
            default:
                return active;
        }
    }

    /** Call when the camera surface loses focus or the XServer display is torn down. */
    public void cancel() {
        if (active) finishGesture(false);
    }

    private void dispatchRelative(float dx, float dy) {
        float scale = sensitivityPercent / 100.0f;
        float scaledX = dx * scale + fractionalX;
        float scaledY = dy * scale + fractionalY;
        int outX = Math.round(scaledX);
        int outY = Math.round(scaledY);
        fractionalX = scaledX - outX;
        fractionalY = scaledY - outY;
        if (outX != 0 || outY != 0) sink.onRelativeMove(outX, outY);
    }

    private void finishGesture(boolean allowTap) {
        boolean wasTap = allowTap && !dragging;
        active = false;
        dragging = false;
        activePointerId = MotionEvent.INVALID_POINTER_ID;
        pendingX = pendingY = 0f;
        fractionalX = fractionalY = 0f;
        if (wasTap) sink.onTap();
        sink.onGestureEnd();
    }
}
