package dev.aiwolfie.alpineterm;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

/**
 * Draggable floating video icon ([▶]) shown in-app whenever the virtual screen is running or
 * AI is actively operating on it. Tapping it opens the live {@link VScreenActivity} preview.
 */
final class VScreenFab {
    private static float savedX = -1f;
    private static float savedY = -1f;

    private final Activity activity;
    private final VScreenManager vscreen;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final FrameLayout pill;
    private final View dot;
    private boolean attached;

    private final VScreenManager.StateListener stateListener = s -> main.post(this::refresh);
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!attached || activity.isFinishing() || activity.isDestroyed()) return;
            refresh();
            main.postDelayed(this, 2000L);
        }
    };

    private VScreenFab(Activity activity) {
        this.activity = activity;
        this.vscreen = VScreenManager.get(activity);

        pill = new FrameLayout(activity);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xEB0B1420);
        bg.setStroke(dp(1.5f), AlpineUi.BORDER_FROST);
        pill.setBackground(bg);
        pill.setElevation(dp(10));
        pill.setContentDescription("Open virtual screen");

        ImageView icon = new ImageView(activity);
        icon.setImageResource(R.drawable.vscreen_video);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER);
        pill.addView(icon, iconLp);

        dot = new View(activity);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(0xff4ade80);
        dot.setBackground(dotBg);
        FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(dp(10), dp(10), Gravity.TOP | Gravity.END);
        dotLp.setMargins(0, dp(6), dp(6), 0);
        pill.addView(dot, dotLp);

        pill.setOnTouchListener(new View.OnTouchListener() {
            private float downRawX, downRawY, startX, startY;
            private boolean dragged;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        startX = v.getX();
                        startY = v.getY();
                        dragged = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downRawX;
                        float dy = e.getRawY() - downRawY;
                        if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) dragged = true;
                        if (dragged && v.getParent() instanceof View) {
                            View parent = (View) v.getParent();
                            float maxX = Math.max(0f, parent.getWidth() - v.getWidth());
                            float maxY = Math.max(0f, parent.getHeight() - v.getHeight());
                            float nx = Math.max(0f, Math.min(maxX, startX + dx));
                            float ny = Math.max(0f, Math.min(maxY, startY + dy));
                            v.setX(nx);
                            v.setY(ny);
                            savedX = nx;
                            savedY = ny;
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragged) {
                            VScreenOverlay.show(activity, VScreenFab.this::refresh);
                            refresh();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    static VScreenFab attach(Activity activity) {
        VScreenFab fab = new VScreenFab(activity);
        View content = activity.findViewById(android.R.id.content);
        if (content instanceof ViewGroup) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    fab.dp(52), fab.dp(52), Gravity.END | Gravity.CENTER_VERTICAL);
            lp.setMargins(0, 0, fab.dp(14), 0);
            ((ViewGroup) content).addView(fab.pill, lp);
            fab.pill.post(() -> {
                if (savedX >= 0f && savedY >= 0f && fab.pill.getParent() instanceof View) {
                    View p = (View) fab.pill.getParent();
                    float maxX = Math.max(0f, p.getWidth() - fab.pill.getWidth());
                    float maxY = Math.max(0f, p.getHeight() - fab.pill.getHeight());
                    fab.pill.setX(Math.min(savedX, maxX));
                    fab.pill.setY(Math.min(savedY, maxY));
                }
            });
        }
        return fab;
    }

    void onResume() {
        attached = true;
        vscreen.addStateListener(stateListener);
        refresh();
        main.removeCallbacks(ticker);
        main.postDelayed(ticker, 2000L);
    }

    void onPause() {
        attached = false;
        main.removeCallbacks(ticker);
        vscreen.removeStateListener(stateListener);
        if (activity.isFinishing()) VScreenOverlay.dismissActive();
    }

    void refresh() {
        if (VScreenOverlay.isShowingFor(activity)) {
            pill.setVisibility(View.GONE);
            return;
        }
        VScreenManager.State s = vscreen.state();
        long sinceAi = System.currentTimeMillis() - vscreen.aiUsedAt();
        boolean aiRecent = vscreen.aiUsedAt() > 0 && sinceAi < 15_000L;
        boolean show = s.running() || s.phase == VScreenManager.Phase.STARTING || aiRecent;
        pill.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            boolean aiHot = vscreen.aiUsedAt() > 0 && sinceAi < 6_000L;
            ((GradientDrawable) dot.getBackground()).setColor(aiHot ? AlpineUi.GREEN : AlpineUi.CYAN);
            GradientDrawable bg = (GradientDrawable) pill.getBackground();
            bg.setStroke(dp(aiHot ? 2f : 1.5f), aiHot ? AlpineUi.GREEN : AlpineUi.BORDER_FROST);
        }
    }

    private int dp(float value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
