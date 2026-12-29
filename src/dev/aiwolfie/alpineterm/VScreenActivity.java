package dev.aiwolfie.alpineterm;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Live Virtual Screen viewer window (AntiGem-style): displays the touchable virtual display,
 * text input bar, Back / Apps / To my screen / Stop actions.
 */
public final class VScreenActivity extends Activity {
    private static final int BG = 0xff0c0e14, PANEL = 0xff141824, CARD = 0xff1a2030, BORDER = 0xff262b3b;
    private static final int INK = 0xfff1f5f9, BLUE = 0xff60a5fa, MUTED = 0xff94a3b8, GREEN = 0xff4ade80, ERR = 0xffff8a80;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object previewOwner = new Object();
    private VScreenManager vscreen;
    private VScreenView screenView;
    private LinearLayout offOverlay, inputRow, bottomBar;
    private TextView appLabelView, statusDot, statusLabel, offTitle, offError, startButton;
    private EditText typeInput;
    private boolean starting;
    private volatile boolean resumed;
    private List<VScreenManager.Task> latestTasks = Collections.emptyList();

    private final VScreenManager.StateListener stateListener = s -> main.post(this::refreshUi);

    static void open(Activity activity) {
        activity.startActivity(new Intent(activity, VScreenActivity.class));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private TextView label(String text, int size, int color) {
        TextView v = PhoneUi.regular(new TextView(this));
        v.setText(text);
        PhoneUi.size(v,size);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    private TextView barButton(String title, Runnable action) {
        TextView v = label(title, 13, INK);
        v.setGravity(Gravity.CENTER);
        PhoneUi.bold(v);
        v.setClickable(true);
        v.setFocusable(true);
        GradientDrawable bg = shape(CARD, 10);
        bg.setStroke(dp(1), BORDER);
        v.setBackground(bg);
        v.setOnClickListener(view -> action.run());
        return v;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        vscreen = VScreenManager.get(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        setContentView(root);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(PANEL);
        header.setPadding(dp(6), dp(4), dp(12), dp(4));
        root.addView(header, -1, dp(54));

        TextView close = label("", 14, BLUE);
        Controls.back(close);
        close.setOnClickListener(v -> finish());
        header.addView(close, dp(48), -1);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(4), 0, dp(8), 0);
        TextView title = label("Virtual screen", 17, INK);
        PhoneUi.bold(title);
        appLabelView = label("Nothing open", 12, MUTED);
        titles.addView(title, -1, -2);
        titles.addView(appLabelView, -1, -2);
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));

        statusDot = PhoneUi.regular(new TextView(this));
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(MUTED);
        statusDot.setBackground(dot);
        header.addView(statusDot, dp(9), dp(9));

        statusLabel = label("Idle", 12, MUTED);
        statusLabel.setPadding(dp(6), 0, 0, 0);
        header.addView(statusLabel, -2, -2);

        FrameLayout stage = new FrameLayout(this);
        stage.setBackgroundColor(Color.BLACK);
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));

        screenView = new VScreenView(this);
        stage.addView(screenView, new FrameLayout.LayoutParams(-1, -1));

        offOverlay = new LinearLayout(this);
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
        startButton = barButton("Start", this::startVirtualScreen);
        LinearLayout.LayoutParams startSize = new LinearLayout.LayoutParams(dp(140), dp(42));
        startSize.topMargin = dp(14);
        offOverlay.addView(startButton, startSize);
        stage.addView(offOverlay, new FrameLayout.LayoutParams(-1, -1));

        inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setBackgroundColor(PANEL);
        inputRow.setPadding(dp(8), dp(6), dp(8), dp(6));

        typeInput = new EditText(this);
        typeInput.setHint("Type into the focused field");
        typeInput.setHintTextColor(0xff64748b);
        typeInput.setTextColor(INK);
        PhoneUi.size(typeInput,13);
        typeInput.setSingleLine(true);
        typeInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        GradientDrawable inputBg = shape(BG, 10);
        inputBg.setStroke(dp(1), BORDER);
        typeInput.setBackground(inputBg);
        typeInput.setPadding(dp(12), dp(8), dp(12), dp(8));
        inputRow.addView(typeInput, new LinearLayout.LayoutParams(0, dp(42), 1));

        TextView typeBtn = barButton("Type", this::sendTyped);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(dp(64), dp(42));
        tLp.leftMargin = dp(6);
        inputRow.addView(typeBtn, tLp);

        TextView enterBtn = barButton("Enter", () -> sendKey(KeyEvent.KEYCODE_ENTER));
        enterBtn.setTextColor(BLUE);
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(dp(68), dp(42));
        eLp.leftMargin = dp(6);
        inputRow.addView(enterBtn, eLp);
        root.addView(inputRow, -1, -2);

        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setBackgroundColor(PANEL);
        bottomBar.setPadding(dp(8), dp(4), dp(8), dp(10));
        String[] labels = {"Back", "Apps", "To my screen", "Stop"};
        Runnable[] actions = {
                () -> sendKey(KeyEvent.KEYCODE_BACK),
                this::showAppsDialog,
                this::moveFrontToMain,
                this::confirmStop
        };
        for (int i = 0; i < labels.length; i++) {
            TextView b = barButton(labels[i], actions[i]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1);
            lp.setMargins(dp(3), 0, dp(3), 0);
            bottomBar.addView(b, lp);
        }
        root.addView(bottomBar, -1, -2);

        vscreen.addStateListener(stateListener);
        if (!vscreen.state().running()) startVirtualScreen();
        else refreshUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        vscreen.setPreviewVisible(previewOwner, true);
        refreshUi();
        pollTasksLoop();
    }

    @Override
    protected void onPause() {
        resumed = false;
        vscreen.setPreviewVisible(previewOwner, false);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        vscreen.removeStateListener(stateListener);
        super.onDestroy();
    }

    private void pollTasksLoop() {
        if (!resumed) return;
        if (vscreen.state().running()) {
            new Thread(() -> {
                try {
                    latestTasks = vscreen.tasks();
                } catch (Throwable ignored) {}
                main.post(() -> {
                    if (!isFinishing() && !isDestroyed()) refreshUi();
                });
            }, "vscreen-tasks").start();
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
                if (!isFinishing() && !isDestroyed()) {
                    if (finalErr != null) offError.setText(finalErr);
                    refreshUi();
                }
            });
        }, "vscreen-start").start();
    }

    private void sendTyped() {
        final String text = typeInput.getText().toString();
        if (text.isEmpty()) return;
        new Thread(() -> {
            try {
                vscreen.typeText(text);
                main.post(() -> typeInput.setText(""));
            } catch (Exception e) {
                main.post(() -> Toast.makeText(this, "Type failed: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }, "vscreen-type").start();
    }

    private void sendKey(int keyCode) {
        new Thread(() -> {
            try { vscreen.key(keyCode, false); }
            catch (Exception e) {
                main.post(() -> Toast.makeText(this, "Key failed: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }, "vscreen-key").start();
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
            Toast.makeText(this, "Nothing open on the virtual screen", Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(() -> {
            boolean ok = false;
            try { ok = vscreen.moveTask(front.taskId, Display.DEFAULT_DISPLAY); } catch (Exception ignored) {}
            final boolean moved = ok;
            main.post(() -> {
                if (moved) moveTaskToBack(true);
                else Toast.makeText(this, "Could not move app to your screen", Toast.LENGTH_SHORT).show();
            });
        }, "vscreen-move").start();
    }

    private void confirmStop() {
        if (frontVirtualTask() == null) {
            new Thread(() -> {
                vscreen.stop(null);
                main.post(this::finish);
            }, "vscreen-stop").start();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Stop virtual screen?")
                .setMessage("Apps open on the virtual screen will close.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Stop", (d, w) -> new Thread(() -> {
                    vscreen.stop(null);
                    main.post(this::finish);
                }, "vscreen-stop").start())
                .show();
    }

    private void showAppsDialog() {
        PackageManager pm = getPackageManager();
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

        new AlertDialog.Builder(this)
                .setTitle("Open on virtual screen")
                .setItems(names, (d, idx) -> {
                    String pkg = entries.get(idx).getKey();
                    Intent launch = pm.getLaunchIntentForPackage(pkg);
                    if (launch == null) return;
                    new Thread(() -> {
                        try {
                            vscreen.pullOver(pkg);
                            vscreen.launch(launch);
                            Thread.sleep(600);
                            if (!vscreen.keepOnVirtual(pkg)) {
                                main.post(() -> Toast.makeText(this, pkg + " refused virtual screen", Toast.LENGTH_SHORT).show());
                            }
                        } catch (Exception e) {
                            main.post(() -> Toast.makeText(this, "Open failed: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                        }
                    }, "vscreen-open").start();
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    private void refreshUi() {
        VScreenManager.State s = vscreen.state();
        boolean running = s.running();
        screenView.setVisibility(running ? View.VISIBLE : View.INVISIBLE);
        offOverlay.setVisibility(running ? View.GONE : View.VISIBLE);
        inputRow.setVisibility(running ? View.VISIBLE : View.GONE);
        bottomBar.setVisibility(running ? View.VISIBLE : View.GONE);

        if (running) {
            VScreenManager.Task front = frontVirtualTask();
            appLabelView.setText(front != null && !front.pkg.isEmpty()
                    ? appLabel(front.pkg) + "  ·  " + s.logicalWidth() + "×" + s.logicalHeight()
                    : "Display " + s.displayId + "  ·  " + s.logicalWidth() + "×" + s.logicalHeight());
            boolean active = System.currentTimeMillis() - vscreen.aiUsedAt() < 5000L;
            ((GradientDrawable) statusDot.getBackground()).setColor(active ? GREEN : MUTED);
            statusLabel.setText(active ? "AI active" : "Idle");
            statusLabel.setTextColor(active ? GREEN : MUTED);
        } else {
            appLabelView.setText(starting ? "Starting…" : "Off");
            ((GradientDrawable) statusDot.getBackground()).setColor(MUTED);
            statusLabel.setText("Off");
            statusLabel.setTextColor(MUTED);
            offTitle.setText(starting ? "Starting virtual screen…" : "Virtual screen is off");
            startButton.setVisibility(starting ? View.GONE : View.VISIBLE);
            if (!starting && s.message != null && !s.message.isEmpty()) offError.setText(s.message);
        }
    }
}
