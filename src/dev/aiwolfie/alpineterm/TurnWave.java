package dev.aiwolfie.alpineterm;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/** A traveling pulse. No animator or callbacks remain active while hidden. */
final class TurnWave extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean light;

    TurnWave(Context context, boolean light) {
        super(context);
        this.light = light;
        paint.setStrokeCap(Paint.Cap.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        paint.setStrokeWidth(w * .105f);
        paint.setShader(new LinearGradient(0, 0, w, 0,
                light ? 0xff653dc4 : 0xffb69aff, light ? 0xff006f88 : 0xff51e6db,
                Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas canvas) {
        boolean animate = isShown() && getWindowVisibility() == VISIBLE && ValueAnimator.areAnimatorsEnabled();
        double phase = animate ? SystemClock.uptimeMillis() % 1200 * Math.PI / 600 : 2.2;
        float cy = getHeight() * .5f;
        for (int i=0; i<5; i++) {
            float x = getWidth() * (.1f + i * .2f);
            double pulse = .5 + .5 * Math.cos(phase - i * 1.1);
            float half = cy * (.15f + .64f * (float)(pulse * pulse));
            canvas.drawLine(x, cy-half, x, cy+half, paint);
        }
        if (animate) postInvalidateDelayed(32);
    }
}
