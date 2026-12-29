package dev.aiwolfie.alpineterm;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.widget.ImageButton;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * In-place modal virtual screen viewer overlay rendered directly over the current activity
 * (terminal, Settings, OpenCode, or MCP) when tapping the floating video button.
 */
final class VScreenOverlay {
    private static final int BG = AlpineUi.BG;
    private static final int PANEL = AlpineUi.SURFACE;
    private static final int CARD = AlpineUi.CARD;
    private static final int BORDER = AlpineUi.BORDER_FROST;
    private static final int INK = AlpineUi.INK;
    private static final int BLUE = AlpineUi.ICE;
    private static final int MUTED = AlpineUi.MUTED;
    private static final int GREEN = AlpineUi.GREEN;
    private static final int AMBER = AlpineUi.AMBER;
    private static final int ERR = AlpineUi.ERR;

    private static WeakReference<VScreenOverlay> activeRef = new WeakReference<>(null);

    private final Activity activity;
    private final VScreenManager vscreen;
    private final Runnable onDismissCallback;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object previewOwner = new Object();
    private final Dialog dialog;

    private VScreenView screenView;
    private LinearLayout offOverlay, bottomBar, inputRow;
    private ImageButton keyboard;
    private final View.OnLayoutChangeListener hostSize = (v,l,t,r,b,ol,ot,or,ob) -> fitWindow();
    private TextView appLabelView, statusDot, statusLabel, offTitle, offError, startButton;
    private EditText typeInput;
    private boolean starting;
    private boolean open = true;
    private List<VScreenManager.Task> latestTasks = Collections.emptyList();

    private final VScreenManager.StateListener stateListener = s -> main.post(this::refreshUi);

    private VScreenOverlay(Activity activity, Runnable onDismissCallback) {
        this.activity = activity;
        this.vscreen = VScreenManager.get(activity);
        this.onDismissCallback = onDismissCallback;

        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(true);

        LinearLayout sheet = buildContent();
        dialog.setContentView(sheet);

        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.72f);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

            w.setGravity(Gravity.CENTER);
            fitWindow();
        }

        activity.getWindow().getDecorView().addOnLayoutChangeListener(hostSize);
        dialog.setOnDismissListener((DialogInterface d) -> {
            open = false;
            activity.getWindow().getDecorView().removeOnLayoutChangeListener(hostSize);
            vscreen.setPreviewVisible(previewOwner, false);
            vscreen.removeStateListener(stateListener);
            activeRef = new WeakReference<>(null);
            if (this.onDismissCallback != null) this.onDismissCallback.run();
        });
    }

    private void fitWindow() {
        Window window = dialog.getWindow();
        if (window == null) return;
        View host = activity.getWindow().getDecorView();
        int width = host.getWidth();
        int height = host.getHeight();
        if (width <= 0 || height <= 0) return;
        VScreenManager.State state = vscreen.state();
        boolean wide = state.running() && state.logicalWidth() > state.logicalHeight();
        int w = Math.min(width - dp(16), dp(wide ? 1200 : 480));
        int h = height < dp(560) ? -1 : Math.min(height - dp(56),
                wide ? Math.round(w * (float) state.logicalHeight() / state.logicalWidth())
                        + dp(inputRow.getVisibility() == View.VISIBLE ? 202 : 138) : dp(900));
        if (w > 0 && (window.getAttributes().width != w || window.getAttributes().height != h))
            window.setLayout(w, h);
    }

    static boolean isShowingFor(Activity activity) {
        VScreenOverlay cur = activeRef.get();
        return cur != null && cur.open && cur.activity == activity && cur.dialog.isShowing();
    }

    static void show(Activity activity, Runnable onDismiss) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        VScreenOverlay existing = activeRef.get();
        if (existing != null && existing.dialog.isShowing()) {
            if (existing.activity == activity) return;
            try { existing.dialog.dismiss(); } catch (Exception ignored) {}
        }
        VScreenOverlay overlay = new VScreenOverlay(activity, onDismiss);
        activeRef = new WeakReference<>(overlay);
        overlay.vscreen.addStateListener(overlay.stateListener);
        overlay.vscreen.setPreviewVisible(overlay.previewOwner, true);
        overlay.dialog.show();
        if (!overlay.vscreen.state().running()) overlay.startVirtualScreen();
        else overlay.refreshUi();
        overlay.pollTasksLoop();
    }

    static void dismissActive() {
        VScreenOverlay cur = activeRef.get();
        if (cur != null && cur.dialog.isShowing()) {
            try { cur.dialog.dismiss(); } catch (Exception ignored) {}
        }
    }

    private LinearLayout buildContent() {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable rootBg = shape(PANEL, 18);
        rootBg.setStroke(Math.max(1, dp(1)), BORDER);
        root.setBackground(rootBg);
        root.setClipToOutline(true);

        // Header
        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(PANEL);
        header.setPadding(dp(2), dp(3), dp(4), dp(3));
        root.addView(header, -1, dp(54));

        header.addView(iconButton(R.drawable.vs_down, "Collapse", dialog::dismiss), dp(48), dp(48));

        LinearLayout titles = new LinearLayout(activity);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(4), 0, dp(8), 0);
        TextView title = label("Virtual screen", 16, INK);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        appLabelView = label("No app open", 12, MUTED);
        title.setSingleLine();
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        appLabelView.setSingleLine();
        appLabelView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titles.addView(title, -1, -2);
        titles.addView(appLabelView, -1, -2);
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));

        statusDot = new TextView(activity);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(MUTED);
        statusDot.setBackground(dot);
        header.addView(statusDot, dp(8), dp(8));

        statusLabel = label("Idle", 12, MUTED);
        statusLabel.setPadding(dp(6), 0, 0, 0);
        header.addView(statusLabel, -2, -2);
        keyboard = iconButton(R.drawable.keyboard, "Toggle text input", this::toggleInput);
        header.addView(keyboard, dp(48), dp(48));

        // Live display surface
        FrameLayout stage = new FrameLayout(activity);
        stage.setBackgroundColor(Color.BLACK);
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));

        screenView = new VScreenView(activity);
        stage.addView(screenView, new FrameLayout.LayoutParams(-1, -1));

        offOverlay = new LinearLayout(activity);
        offOverlay.setOrientation(LinearLayout.VERTICAL);
        offOverlay.setGravity(Gravity.CENTER);
        offOverlay.setPadding(dp(24), dp(24), dp(24), dp(24));
        offTitle = label("Virtual screen is off", 15, INK);
        offTitle.setGravity(Gravity.CENTER);
        offOverlay.addView(offTitle, -1, -2);
        offError = label("", 12, ERR);
        offError.setGravity(Gravity.CENTER);
        offError.setPadding(0, dp(8), 0, 0);
        offOverlay.addView(offError, -1, -2);
        startButton = barButton("Start virtual screen", this::startVirtualScreen);
        LinearLayout.LayoutParams startSize = new LinearLayout.LayoutParams(dp(170), dp(42));
        startSize.topMargin = dp(14);
        offOverlay.addView(startButton, startSize);
        stage.addView(offOverlay, new FrameLayout.LayoutParams(-1, -1));

        // Divider + Input bar
        View sep = new View(activity);
        sep.setBackgroundColor(BORDER);
        root.addView(sep, -1, Math.max(1, dp(1)));

        inputRow = new LinearLayout(activity);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setBackgroundColor(PANEL);
        inputRow.setPadding(dp(10), dp(8), dp(10), dp(6));

        typeInput = new EditText(activity);
        typeInput.setHint("Type text");
        typeInput.setHintTextColor(0xff64748b);
        typeInput.setTextColor(INK);
        typeInput.setTextSize(13);
        typeInput.setSingleLine(true);
        typeInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        GradientDrawable inputBg = shape(BG, 10);
        inputBg.setStroke(Math.max(1, dp(1)), BORDER);
        typeInput.setBackground(inputBg);
        typeInput.setPadding(dp(12), dp(8), dp(12), dp(8));
        inputRow.addView(typeInput, new LinearLayout.LayoutParams(0, dp(42), 1));

        TextView typeBtn = label("Type", 13, MUTED);
        typeBtn.setTextColor(AlpineUi.ICE);
        typeBtn.setBackground(AlpineUi.ripple(activity, shape(CARD, 10), 10));
        typeBtn.setGravity(Gravity.CENTER);
        typeBtn.setPadding(dp(10), 0, dp(6), 0);
        typeBtn.setClickable(true);
        typeBtn.setOnClickListener(v -> sendTyped());
        inputRow.addView(typeBtn, dp(60), dp(48));

        TextView enterBtn = label("Enter", 13, BLUE);
        enterBtn.setBackground(AlpineUi.ripple(activity, shape(0xff143649, 10), 10));
        enterBtn.setTypeface(Typeface.DEFAULT_BOLD);
        enterBtn.setGravity(Gravity.CENTER);
        enterBtn.setPadding(dp(6), 0, dp(8), 0);
        enterBtn.setClickable(true);
        enterBtn.setOnClickListener(v -> sendKey(KeyEvent.KEYCODE_ENTER));
        inputRow.addView(enterBtn, dp(64), dp(48));
        inputRow.setVisibility(View.GONE);
        root.addView(inputRow, -1, -2);

        bottomBar = new LinearLayout(activity);
        bottomBar.setBackgroundColor(PANEL);
        bottomBar.setPadding(dp(5), dp(6), dp(5), dp(7));
        addDockAction(R.drawable.vs_back, "Back", () -> sendKey(KeyEvent.KEYCODE_BACK));
        addDockAction(R.drawable.vs_apps, "Apps", this::showAppsDialog);
        addDockAction(R.drawable.vs_rotate, "Rotate", this::chooseOrientation);
        addDockAction(R.drawable.vs_phone, "Move", this::moveFrontToMain);
        addDockAction(R.drawable.vs_stop, "Stop", this::confirmStop);
        root.addView(bottomBar, -1, -2);
        return root;
    }

    private ImageButton iconButton(int icon, String title, Runnable action) {
        ImageButton button = new ImageButton(activity);
        button.setImageResource(icon);
        button.setColorFilter(BLUE);
        button.setContentDescription(title);
        button.setTooltipText(title);
        button.setBackground(AlpineUi.ripple(activity, shape(Color.TRANSPARENT, 12), 12));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void toggleInput() {
        boolean show = inputRow.getVisibility() != View.VISIBLE;
        inputRow.setVisibility(show ? View.VISIBLE : View.GONE);
        keyboard.setColorFilter(show ? AlpineUi.TEAL : BLUE);
        fitWindow();
        android.view.inputmethod.InputMethodManager ime =
                activity.getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (show) {
            typeInput.requestFocus();
            typeInput.post(() -> ime.showSoftInput(typeInput, 0));
        } else {
            ime.hideSoftInputFromWindow(typeInput.getWindowToken(), 0);
            typeInput.clearFocus();
        }
    }

    private void chooseOrientation() {
        String[] choices = {"Auto · follow app", "Landscape", "Portrait"};
        new AlertDialog.Builder(activity).setTitle("Virtual screen orientation")
                .setItems(choices, (d, mode) -> new Thread(() -> {
                    try { vscreen.setOrientation(mode); }
                    catch (Exception e) {
                        main.post(() -> {
                            if (open) Toast.makeText(activity, "Rotation unavailable on this display",
                                    Toast.LENGTH_SHORT).show();
                        });
                    }
                }, "vscreen-orientation").start())
                .setNegativeButton("Cancel", null).show();
    }

    private void addDockAction(int icon, String title, Runnable action) {
        boolean stop = icon == R.drawable.vs_stop;
        boolean rotate = icon == R.drawable.vs_rotate;
        int tint = stop ? 0xffff9096 : rotate ? AlpineUi.TEAL : BLUE;
        int fill = stop ? 0xff301c28 : rotate ? 0xff103133 : 0xff132133;
        TextView button = label(title, 11, stop || rotate ? tint : INK);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine();
        button.setHorizontallyScrolling(false);
        button.setAutoSizeTextTypeUniformWithConfiguration(8, 11, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        button.setFocusable(true);
        button.setTooltipText(icon == R.drawable.vs_phone ? "Move app to phone" : title);
        button.setContentDescription(button.getTooltipText());
        button.setBackground(AlpineUi.ripple(activity, shape(fill, 13), 13));
        android.graphics.drawable.Drawable image = activity.getDrawable(icon).mutate();
        image.setTint(tint);
        button.setCompoundDrawablesWithIntrinsicBounds(null, image, null, null);
        button.setCompoundDrawablePadding(dp(3));
        button.setPadding(dp(2), dp(7), dp(2), dp(6));
        button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(58), 1);
        lp.setMargins(dp(3), 0, dp(3), 0);
        bottomBar.addView(button, lp);
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private TextView label(String text, int size, int color) {
        TextView v = new TextView(activity);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    private TextView barButton(String title, Runnable action) {
        TextView v = label(title, 13, INK);
        v.setGravity(Gravity.CENTER);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setClickable(true);
        v.setFocusable(true);
        GradientDrawable bg = shape(CARD, 10);
        bg.setStroke(Math.max(1, dp(1)), BORDER);
        v.setBackground(AlpineUi.ripple(activity, bg, 10));
        v.setOnClickListener(view -> action.run());
        return v;
    }

    private void pollTasksLoop() {
        if (!open || !dialog.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
        if (vscreen.state().running()) {
            new Thread(() -> {
                try {
                    latestTasks = vscreen.tasks();
                } catch (Throwable ignored) {}
                main.post(this::refreshUi);
            }, "vscreen-overlay-tasks").start();
        }
        main.postDelayed(this::pollTasksLoop, 1500L);
    }

    private void startVirtualScreen() {
        if (starting) return;
        starting = true;
        refreshUi();
        new Thread(() -> {
            String err = null;
            try {
                vscreen.ensureRunning(null);
            } catch (Exception e) {
                err = e.getMessage();
            }
            final String finalErr = err;
            main.post(() -> {
                starting = false;
                if (open && dialog.isShowing()) {
                    if (finalErr != null) offError.setText(finalErr);
                    refreshUi();
                }
            });
        }, "vscreen-overlay-start").start();
    }

    private void sendTyped() {
        final String text = typeInput.getText().toString();
        if (text.isEmpty()) return;
        new Thread(() -> {
            try {
                vscreen.typeText(text);
                main.post(() -> typeInput.setText(""));
            } catch (Exception e) {
                main.post(() -> Toast.makeText(activity, "Type failed: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }, "vscreen-overlay-type").start();
    }

    private void sendKey(int keyCode) {
        new Thread(() -> {
            try { vscreen.key(keyCode, false); }
            catch (Exception e) {
                main.post(() -> Toast.makeText(activity, "Key failed: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }, "vscreen-overlay-key").start();
    }

    private VScreenManager.Task frontVirtualTask() {
        int id = vscreen.state().displayId;
        if (id < 0) return null;
        for (VScreenManager.Task t : latestTasks) {
            if (t.displayId == id) return t;
        }
        return null;
    }

    private void moveFrontToMain() {
        VScreenManager.Task front = frontVirtualTask();
        if (front == null) {
            Toast.makeText(activity, "Nothing open on the virtual screen", Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(() -> {
            boolean ok = false;
            try { ok = vscreen.moveTask(front.taskId, Display.DEFAULT_DISPLAY); } catch (Exception ignored) {}
            final boolean moved = ok;
            main.post(() -> {
                if (moved) {
                    dialog.dismiss();
                    activity.moveTaskToBack(true);
                } else {
                    Toast.makeText(activity, "Could not move app to your screen", Toast.LENGTH_SHORT).show();
                }
            });
        }, "vscreen-overlay-move").start();
    }

    private void confirmStop() {
        if (frontVirtualTask() == null) {
            new Thread(() -> {
                vscreen.stop(null);
                main.post(dialog::dismiss);
            }, "vscreen-overlay-stop").start();
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle("Stop virtual screen?")
                .setMessage("Apps open on the virtual screen will close.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Stop", (d, w) -> new Thread(() -> {
                    vscreen.stop(null);
                    main.post(dialog::dismiss);
                }, "vscreen-overlay-stop").start())
                .show();
    }

    private void showAppsDialog() {
        PackageManager pm = activity.getPackageManager();
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(query, 0);
        Map<String, String> pkgToLabel = new LinkedHashMap<>();
        for (ResolveInfo ri : resolved) {
            String pkg = ri.activityInfo != null ? ri.activityInfo.packageName : null;
            if (pkg == null || vscreen.isOwnPackage(pkg) || pkgToLabel.containsKey(pkg)) continue;
            pkgToLabel.put(pkg, ri.loadLabel(pm).toString());
        }
        List<Map.Entry<String, String>> entries = new ArrayList<>(pkgToLabel.entrySet());
        entries.sort((a, b) -> a.getValue().compareToIgnoreCase(b.getValue()));

        String[] names = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) names[i] = entries.get(i).getValue();

        new AlertDialog.Builder(activity)
                .setTitle("Open on virtual screen")
                .setItems(names, (d, which) -> {
                    String pkg = entries.get(which).getKey();
                    Intent launch = pm.getLaunchIntentForPackage(pkg);
                    if (launch == null) return;
                    new Thread(() -> {
                        try {
                            vscreen.pullOver(pkg);
                            vscreen.launch(launch);
                            Thread.sleep(600);
                            if (!vscreen.keepOnVirtual(pkg)) {
                                main.post(() -> Toast.makeText(activity, pkg + " refused virtual screen", Toast.LENGTH_SHORT).show());
                            }
                        } catch (Exception e) {
                            main.post(() -> Toast.makeText(activity, "Launch failed: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                        }
                    }, "vscreen-overlay-launch").start();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void refreshUi() {
        if (!open || activity.isFinishing() || activity.isDestroyed()) return;
        VScreenManager.State s = vscreen.state();
        boolean running = s.running();
        if (!running && inputRow.getVisibility() == View.VISIBLE) toggleInput();
        fitWindow();
        bottomBar.setVisibility(running ? View.VISIBLE : View.GONE);
        keyboard.setVisibility(running ? View.VISIBLE : View.GONE);
        screenView.invalidate();
        boolean busyStart = starting || s.phase == VScreenManager.Phase.STARTING;
        offOverlay.setVisibility(running ? View.GONE : View.VISIBLE);
        screenView.setVisibility(running ? View.VISIBLE : View.INVISIBLE);

        if (busyStart && !running) {
            offTitle.setText("Starting virtual screen…");
            startButton.setVisibility(View.GONE);
        } else if (!running) {
            offTitle.setText("Virtual screen is off");
            startButton.setVisibility(View.VISIBLE);
            if (s.message != null && !s.message.isEmpty()) offError.setText(s.message);
        }

        VScreenManager.Task front = frontVirtualTask();
        if (running && front != null && !front.pkg.isEmpty()) {
            appLabelView.setText(appLabelFor(front.pkg) + " · "
                    + s.logicalWidth() + "×" + s.logicalHeight());
        } else if (running) {
            appLabelView.setText("No app open");
        } else {
            appLabelView.setText("Off");
        }

        boolean aiActive = (System.currentTimeMillis() - vscreen.aiUsedAt()) < 8000L;
        int badgeColor = !running ? MUTED : (aiActive ? GREEN : BLUE);
        ((GradientDrawable) statusDot.getBackground()).setColor(badgeColor);
        statusLabel.setTextColor(badgeColor);
        statusLabel.setText(!running ? "Off" : (aiActive ? "AI active" : "Idle"));
    }

    private String appLabelFor(String pkg) {
        try {
            PackageManager pm = activity.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }
}
