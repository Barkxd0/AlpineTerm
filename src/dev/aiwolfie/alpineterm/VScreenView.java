package dev.aiwolfie.alpineterm;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

/**
 * Live touchable preview of the virtual screen (up to 30 fps hardware bitmap rendering).
 */
final class VScreenView extends View {
    private final VScreenManager manager;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private Bitmap frame;
    private long lastDraw;
    private volatile boolean pending;
    private float scale = 1f;
    private float offX;
    private float offY;
    private long downTime;

    private final VScreenManager.FrameListener onFrame = () -> {
        if (!pending) {
            pending = true;
            postInvalidateOnAnimation();
        }
    };

    VScreenView(Context context) {
        super(context);
        this.manager = VScreenManager.get(context);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        manager.addFrameListener(onFrame);
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        manager.removeFrameListener(onFrame);
        frame = null;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        long now = SystemClock.uptimeMillis();
        if (pending && now - lastDraw < 33L) {
            postInvalidateDelayed(33L - (now - lastDraw));
        } else if (pending || frame == null) {
            pending = false;
            lastDraw = now;
            Bitmap latest = manager.hardwareFrame();
            if (latest != null) frame = latest;
        }
        Bitmap b = frame;
        if (b == null) return;
        VScreenManager.State s = manager.state();
        if (!s.running()) return;
        float lw = s.logicalWidth();
        float lh = s.logicalHeight();
        if (lw <= 0f || lh <= 0f) return;
        scale = Math.min(getWidth() / lw, getHeight() / lh);
        offX = (getWidth() - lw * scale) / 2f;
        offY = (getHeight() - lh * scale) / 2f;
        matrix.set(manager.bufferToLogical(s.rotation, b.getWidth(), b.getHeight()));
        matrix.postScale(scale, scale);
        matrix.postTranslate(offX, offY);
        if (b.getConfig() == Bitmap.Config.HARDWARE && !canvas.isHardwareAccelerated()) return;
        canvas.drawBitmap(b, matrix, paint);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        VScreenManager.State s = manager.state();
        if (!s.running() || scale <= 0f) return false;
        float x = Math.max(0f, Math.min(s.logicalWidth() - 1f, (event.getX() - offX) / scale));
        float y = Math.max(0f, Math.min(s.logicalHeight() - 1f, (event.getY() - offY) / scale));
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downTime = SystemClock.uptimeMillis();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                manager.motionAsync(MotionEvent.ACTION_DOWN, x, y, downTime);
                break;
            case MotionEvent.ACTION_MOVE:
                manager.motionAsync(MotionEvent.ACTION_MOVE, x, y, downTime);
                break;
            case MotionEvent.ACTION_UP:
                manager.motionAsync(MotionEvent.ACTION_UP, x, y, downTime);
                break;
            case MotionEvent.ACTION_CANCEL:
                manager.motionAsync(MotionEvent.ACTION_CANCEL, x, y, downTime);
                break;
            default:
                break;
        }
        return true;
    }
}
