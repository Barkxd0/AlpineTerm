package dev.aiwolfie.alpineterm;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.termux.terminal.KeyHandler;
import com.termux.terminal.TerminalSession;
import com.termux.terminal.TerminalSessionClient;
import com.termux.view.TerminalView;
import com.termux.view.TerminalViewClient;
import java.io.File;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class ClassicActivity extends Activity implements TerminalViewClient, TerminalSessionClient {
    private static final String KEYS =
            "ESC TAB CTRL ALT - HOME UP END PGUP\n" +
            "LEFT DOWN RIGHT PGDN BACKSPACE ENTER";
    private static final Map<String, Integer> CODES = new HashMap<>();
    static {
        String[] tags = {"ESC", "TAB", "HOME", "END", "UP", "DOWN", "LEFT", "RIGHT",
                "PGUP", "PGDN", "BACKSPACE", "DEL", "ENTER", "INSERT", "SPACE"};
        int[] codes = {KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_MOVE_HOME,
                KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PAGE_UP,
                KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL,
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_INSERT, KeyEvent.KEYCODE_SPACE};
        for (int i = 0; i < tags.length; i++) CODES.put(tags[i], codes[i]);
    }

    private TerminalView terminal;
    private LinearLayout layout;
    private LinearLayout keyRows;
    private TextView status;
    private AlpineSession session;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean ready;
    private boolean ctrl, alt, shift;
    private int fontSize = 14;

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(Color.BLACK);

        TextView mode = PhoneUi.regular(new TextView(this));
        mode.setText(Recovery.prefs(this).contains("report")
                ? "Classic  ·  View crash details" : "Alpine  ·  Classic     ›     Interface settings");
        mode.setTextColor(AlpineUi.ICE);
        mode.setBackgroundColor(AlpineUi.SURFACE);
        mode.setGravity(Gravity.CENTER_VERTICAL);
        mode.setPadding(dp(14),0,dp(10),0);
        mode.setTextSize(14);
        mode.setOnClickListener(v -> showRecovery());
        layout.addView(mode, new LinearLayout.LayoutParams(-1,dp(44)));
        FrameLayout frame = new FrameLayout(this);
        terminal = new TerminalView(this, null);
        terminal.setTerminalViewClient(this);
        terminal.setFocusableInTouchMode(true);
        terminal.setFocusable(true);
        terminal.setBackgroundColor(Color.BLACK);
        terminal.setTextSize(dp(fontSize));
        terminal.setTypeface(Typeface.MONOSPACE);
        terminal.setOnCreateContextMenuListener((menu, v, info) -> {
            menu.add("Package store").setOnMenuItemClickListener(item -> { StoreActivity.open(this); return true; });
            menu.add("Files and storage").setOnMenuItemClickListener(item -> { FilesActivity.open(this); return true; });
            menu.add("Project storage").setOnMenuItemClickListener(item -> { ProjectStorage.show(this); return true; });
            menu.add("OpenCode patch").setOnMenuItemClickListener(item -> { OpenCodePatchActivity.open(this); return true; });
            menu.add("Notification settings").setOnMenuItemClickListener(item -> {
                startActivity(new android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName()));
                return true;
            });
            menu.add("Paste").setOnMenuItemClickListener(item -> { paste(); return true; });
            menu.add("Select all").setOnMenuItemClickListener(item -> { terminal.selectTranscript(); return true; });
            menu.add("Clear scrollback").setOnMenuItemClickListener(item -> { clearScrollback(); return true; });
            menu.add("Restart Alpine").setOnMenuItemClickListener(item -> { restartSession(); return true; });
        });
        frame.addView(terminal, new FrameLayout.LayoutParams(-1, -1));

        status = PhoneUi.regular(new TextView(this));
        status.setText("Preparing Alpine Linux…");
        status.setTextColor(AlpineUi.ICE);
        status.setTextSize(16);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(24), dp(24), dp(24), dp(24));
        status.setBackgroundColor(0xcc0b2233);
        frame.addView(status, new FrameLayout.LayoutParams(-1, -1));

        layout.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));

        keyRows = new LinearLayout(this);
        keyRows.setOrientation(LinearLayout.VERTICAL);
        keyRows.setBackgroundColor(AlpineUi.SURFACE);
        layout.addView(keyRows, new LinearLayout.LayoutParams(-1, -2));
        buildKeys();
        setContentView(layout);

        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            layout.setOnApplyWindowInsetsListener((v, insets) -> {
                int all = WindowInsets.Type.systemBars()
                        | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout();
                android.graphics.Insets p = insets.getInsets(all);
                v.setPadding(p.left, p.top, p.right, p.bottom);
                return WindowInsets.CONSUMED;
            });
        }

        prepare();
    }

    private void showRecovery() {
        String report = Recovery.prefs(this).getString("report", null);
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle("Classic terminal")
                .setMessage("Switching layouts closes this shell. Files stay in Alpine."
                        + (report == null ? "" : "\n\n" + report))
                .setNegativeButton("Stay here", null)
                .setPositiveButton("Use shell switcher", (d,w) -> Recovery.open(this,true));
        if (report != null) dialog.setNeutralButton("Copy details", (d,w) -> copyText(report));
        dialog.show();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        ProjectStorage.result(this, code, null);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && !isFinishing()) SessionService.restoreNotification();
    }

    private void prepare() {
        new Thread(() -> {
            try {
                File files = getFilesDir();
                Rootfs.ensure(this,
                        new File(files, "rootfs"),
                        new File(files, "tmp"),
                        new File(files, "proot"),
                        new File(files, "shared"));
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    status.setVisibility(View.GONE);
                    ready = true;
                    startSession();
                });
                // Optional integrations and cache cleanup must not hold up the first shell.
                if (isDestroyed() || isFinishing()) return;
                try { OpenCodePatch.startBackground(getApplicationContext()); }
                catch (Throwable t) { android.util.Log.w("AlpineTerm", "OpenCode patch startup", t); }
            } catch (Throwable t) {
                runOnUiThread(() -> status.setText("Setup failed: " + t.getMessage()
                        + "\n\n" + t.getClass().getSimpleName()));
            }
        }, "alpine-setup").start();
    }

    private void startSession() {
        if (!ready) return;
        if (session != null) session.close();
        session = new AlpineSession(this, this, (endedSession, code) -> {
            if (terminal != null) terminal.onScreenUpdated();
        });
        terminal.attachSession(session);
        terminal.requestFocus();
        session.start();
        keyboard(true);
    }

    private void restartSession() {
        if (!ready) return;
        startSession();
    }

    private void buildKeys() {
        keyRows.removeAllViews();
        for (String line : KEYS.split("\n")) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (String key : line.trim().split("\\s+")) {
                TextView view = PhoneUi.regular(new TextView(this));
                view.setTag(key);
                view.setContentDescription(key);
                view.setText(key.equals("UP") ? "↑" : key.equals("DOWN") ? "↓"
                        : key.equals("LEFT") ? "←" : key.equals("RIGHT") ? "→"
                        : key.equals("TAB") ? "↹" : key.equals("BACKSPACE") ? "⌫"
                        : key.equals("ENTER") ? "⏎" : key);
                view.setGravity(Gravity.CENTER);
                view.setTextColor(AlpineUi.INK);
                view.setTextSize(key.length() == 1 ? 17 : key.length() > 5 ? 10 : 12);
                view.setOnClickListener(v -> pressKey(key));
                row.addView(view, new LinearLayout.LayoutParams(0, dp(40), 1));
            }
            keyRows.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        highlightModifiers();
    }

    private void highlightModifiers() {
        for (int i = 0; i < keyRows.getChildCount(); i++) {
            LinearLayout row = (LinearLayout) keyRows.getChildAt(i);
            for (int k = 0; k < row.getChildCount(); k++) {
                View view = row.getChildAt(k);
                String tag = (String) view.getTag();
                boolean lit = (ctrl && "CTRL".equals(tag)) || (alt && "ALT".equals(tag))
                        || (shift && "SHIFT".equals(tag));
                view.setBackgroundColor(lit ? AlpineUi.PRIMARY : Color.TRANSPARENT);
            }
        }
    }

    private void clearModifiers() {
        ctrl = alt = shift = false;
        highlightModifiers();
    }

    private void pressKey(String key) {
        if (session == null) return;
        switch (key) {
            case "CTRL": ctrl = !ctrl; highlightModifiers(); return;
            case "ALT": alt = !alt; highlightModifiers(); return;
            case "SHIFT": shift = !shift; highlightModifiers(); return;
            case "PASTE": paste(); return;
        }
        if (session.isEnded()) {
            if ("ENTER".equals(key)) restartSession();
            return;
        }
        if (terminal.mEmulator == null) return;
        int mod = (ctrl ? KeyHandler.KEYMOD_CTRL : 0)
                | (alt ? KeyHandler.KEYMOD_ALT : 0)
                | (shift ? KeyHandler.KEYMOD_SHIFT : 0);
        if ("SPACE".equals(key)) terminal.inputCodePoint(' ', ctrl, alt);
        else if (CODES.containsKey(key)) terminal.handleKeyCode(CODES.get(key), mod);
        else terminal.inputCodePoint((shift ? key.toUpperCase(Locale.ROOT) : key).codePointAt(0), ctrl, alt);
        clearModifiers();
        terminal.requestFocus();
    }

    private void clearScrollback() {
        if (session == null || session.getEmulator() == null) return;
        session.getEmulator().getScreen().clearTranscript();
        terminal.setTopRow(0);
        terminal.invalidate();
    }

    private void keyboard(boolean show) {
        InputMethodManager ime = getSystemService(InputMethodManager.class);
        if (show) {
            terminal.requestFocus();
            ime.showSoftInput(terminal, 0);
        } else {
            ime.hideSoftInputFromWindow(terminal.getWindowToken(), 0);
        }
    }

    private void copyText(String text) {
        if (text == null || text.isEmpty()) return;
        try {
            getSystemService(ClipboardManager.class).setPrimaryClip(
                    ClipData.newPlainText("Terminal", text));
        } catch (RuntimeException e) {
            toast("Copy failed");
        }
    }

    private void paste() {
        if (session == null || session.isEnded()) return;
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0 || clip.getItemAt(0).getText() == null) {
            toast("Clipboard is empty");
            return;
        }
        String text = clip.getItemAt(0).getText().toString();
        if (text.length() > 100000) {
            toast("Clipboard text is too large");
            return;
        }
        Runnable put = () -> {
            if (session != null && !session.isEnded() && terminal.mEmulator != null) {
                terminal.setTopRow(0);
                session.getEmulator().paste(text);
            }
        };
        if (text.chars().anyMatch(ch -> ch < 32 || ch == 127)) {
            new AlertDialog.Builder(this)
                    .setTitle("Paste multiple lines or control characters?")
                    .setMessage("This may run commands in Alpine.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Paste", (d, w) -> put.run())
                    .show();
        } else {
            put.run();
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void setTextSizeSp(int size) {
        fontSize = Math.max(8, Math.min(34, size));
        terminal.setTextSize(dp(fontSize));
        terminal.invalidate();
    }

    @Override
    public void onBackPressed() {
        if (terminal.isSelectingText()) {
            terminal.stopTextSelectionMode();
        } else {
            moveTaskToBack(true);
        }
    }

    @Override
    protected void onDestroy() {
        if (terminal != null) terminal.stopTextSelectionMode();
        if (session != null) session.close();
        super.onDestroy();
    }

    // TerminalViewClient
    @Override
    public float onScale(float scale) {
        if (scale > 1.055f || scale < 0.945f) {
            setTextSizeSp(fontSize + (scale > 1 ? 1 : -1));
            return 1f;
        }
        return scale;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        // TerminalView handles taps inside its own bounds.
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN && terminal != null
                && terminal.isSelectingText()) {
            android.graphics.Rect bounds = new android.graphics.Rect();
            if (!terminal.getGlobalVisibleRect(bounds)
                    || !bounds.contains((int) event.getX(), (int) event.getY())) {
                terminal.stopTextSelectionMode();
            }
        }
        return super.dispatchTouchEvent(event);
    }

    @Override public void onSingleTapUp(MotionEvent event) { keyboard(true); }
    @Override public boolean shouldBackButtonBeMappedToEscape() { return false; }
    @Override public boolean shouldEnforceCharBasedInput() { return false; }
    @Override public boolean shouldUseCtrlSpaceWorkaround() { return true; }
    @Override public boolean isTerminalViewSelected() { return terminal.hasFocus(); }
    @Override public void copyModeChanged(boolean copyMode) { if (copyMode) clearModifiers(); }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event, TerminalSession s) {
        if (session != null && session.isEnded() && keyCode == KeyEvent.KEYCODE_ENTER) {
            restartSession();
            return true;
        }
        if (!KeyEvent.isModifierKey(keyCode) && (ctrl || alt || shift)) {
            terminal.post(this::clearModifiers);
        }
        return false;
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent event) { return false; }
    @Override public boolean onLongPress(MotionEvent event) { return false; }
    @Override public boolean readControlKey() { return ctrl; }
    @Override public boolean readAltKey() { return alt; }
    @Override public boolean readShiftKey() { return shift; }
    @Override public boolean readFnKey() { return false; }

    @Override
    public boolean onCodePoint(int codePoint, boolean controlled, TerminalSession s) {
        if (session != null && session.isEnded()
                && (codePoint == 10 || codePoint == 13 || (controlled && codePoint == 'm'))) {
            restartSession();
            return true;
        }
        if (ctrl || alt || shift) clearModifiers();
        return false;
    }

    @Override public void onEmulatorSet() {}

    // TerminalSessionClient
    @Override
    public void onTextChanged(TerminalSession changedSession) {
        if (terminal != null && terminal.mTermSession == changedSession) terminal.onScreenUpdated();
    }
    @Override public void onTitleChanged(TerminalSession changedSession) {
        if (session == changedSession && hasWindowFocus() && changedSession.getEmulator() != null) {
            DisplayActivity.title(this,changedSession.getEmulator().getTitle());
        }
        onTextChanged(changedSession);
    }
    @Override public void onSessionFinished(TerminalSession finishedSession) {}
    @Override public void onCopyTextToClipboard(TerminalSession s, String text) { copyText(text); }
    @Override public void onPasteTextFromClipboard(TerminalSession s) { paste(); }
    @Override public void onBell(TerminalSession s) {}
    @Override public void onColorsChanged(TerminalSession s) { onTextChanged(s); }
    @Override public void onTerminalCursorStateChange(boolean state) {}
    @Override public Integer getTerminalCursorStyle() { return 0; }

    // Logging callbacks
    @Override public void logError(String tag, String message) { android.util.Log.e(tag, message); }
    @Override public void logWarn(String tag, String message) { android.util.Log.w(tag, message); }
    @Override public void logInfo(String tag, String message) { android.util.Log.i(tag, message); }
    @Override public void logDebug(String tag, String message) { android.util.Log.d(tag, message); }
    @Override public void logVerbose(String tag, String message) { android.util.Log.v(tag, message); }
    @Override public void logStackTraceWithMessage(String tag, String message, Exception e) { android.util.Log.e(tag, message, e); }
    @Override public void logStackTrace(String tag, Exception e) { android.util.Log.e(tag, "Terminal error", e); }
}
