package dev.aiwolfie.alpineterm;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.ClipboardManager;
import android.graphics.Color;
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

public final class MainActivity extends Activity implements TerminalViewClient, TerminalSessionClient {
    private static final String KEYS =
            "ESC TAB CTRL ALT - UP HOME END\n" +
            "PGUP PGDN / BACKSPACE LEFT DOWN RIGHT ENTER";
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
        boolean restoreChat = state==null && Intent.ACTION_MAIN.equals(getIntent().getAction())
                && getSharedPreferences("chat",MODE_PRIVATE).getBoolean("resumeChat",false);
        // Some launchers push another root above the active chat on icon taps.
        if (!isTaskRoot() && Intent.ACTION_MAIN.equals(getIntent().getAction())
                && getIntent().hasCategory(Intent.CATEGORY_LAUNCHER)) {
            finish();
            return;
        }
        if (!Recovery.prefs(this).getBoolean("modern",true)) {
            Recovery.open(this,false);
            return;
        }
        prefs = getSharedPreferences("terminal", MODE_PRIVATE);
        fontSize = prefs.getInt("size", AlpineUi.defaultFont(this));
        getWindow().setStatusBarColor(PANEL);
        getWindow().setNavigationBarColor(PANEL);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(AlpineUi.BG);

        applyAwake();
        addToolbar();
        screen = new FrameLayout(this);
        FrameLayout frame = screen;
        frame.setPadding(dp(4),dp(3),dp(4),dp(2));
        terminal = new TerminalView(this, null);
        terminal.setTerminalViewClient(this);
        terminal.setFocusableInTouchMode(true);
        terminal.setFocusable(true);
        palette();
        terminal.setTextSize(dp(fontSize));
        terminal.setTypeface(Typeface.MONOSPACE);
        terminal.setOnCreateContextMenuListener((menu, v, info) -> {
            menu.add("Paste").setOnMenuItemClickListener(item -> { paste(); return true; });
            menu.add("Select all").setOnMenuItemClickListener(item -> { terminal.selectTranscript(); return true; });
            menu.add("Clear scrollback").setOnMenuItemClickListener(item -> { clearScrollback(); return true; });
            menu.add("Restart Alpine").setOnMenuItemClickListener(item -> { restartSession(); return true; });
        });
        frame.addView(terminal, new FrameLayout.LayoutParams(-1, -1));

        status = PhoneUi.regular(new TextView(this));
        status.setText("Preparing Alpine Linux…");
        status.setTextColor(AlpineUi.ICE);
        PhoneUi.size(status,16);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(24), dp(24), dp(24), dp(24));
        status.setBackgroundColor(0xd9070b11);
        frame.addView(status, new FrameLayout.LayoutParams(-1, -1));

        layout.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));

        keyRows = new LinearLayout(this);
        keyRows.setOrientation(LinearLayout.VERTICAL);
        keyRows.setBackgroundColor(PANEL);
        keyRows.setPadding(dp(6),dp(4),dp(6),dp(6));
        wide = getResources().getConfiguration().screenWidthDp >= 800;
        layout.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            int width = r-l-v.getPaddingLeft()-v.getPaddingRight();
            int height = b-t-v.getPaddingTop()-v.getPaddingBottom();
            boolean single = width >= dp(800) || (width >= dp(600) && height < dp(480));
            if (wide != single) { wide = single; v.post(this::buildKeys); }
        });
        layout.addView(keyRows, new LinearLayout.LayoutParams(-1, -2));
        buildKeys();
        setContentView(layout);
        vscreenFab = VScreenFab.attach(this);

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

        pendingIntent = getIntent();
        reopenChat=restoreChat;
        prepare();
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        if (Intent.ACTION_MAIN.equals(intent.getAction()) && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) return;
        setIntent(intent);
        pendingIntent = intent;
        if (ready) processPendingIntent();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        ProjectStorage.result(this, code, this::startSession);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && !isFinishing()) SessionService.restoreNotification();
    }

    private void prepare() {
        new Thread(() -> {
            try {
                File files = getFilesDir();
                File tmpDir = new File(files, "tmp");
                Rootfs.ensure(this,
                        new File(files, "rootfs"),
                        tmpDir,
                        new File(files, "proot"),
                        new File(files, "shared"));
                ProjectStorage.output(this);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    status.setVisibility(View.GONE);
                    ready = true;
                    startSession();
                    ProjectStorage.ensureOnStartup(this);
                    boolean restore = reopenChat && pendingIntent!=null && Intent.ACTION_MAIN.equals(pendingIntent.getAction());
                    reopenChat=false;
                    processPendingIntent();
                    if(restore && !isFinishing()) ChatActivity.open(this,null);
                });
                // Optional integrations and cache cleanup must not hold up the first shell.
                if (isDestroyed() || isFinishing()) return;
                try { OpenCodePatch.startBackground(getApplicationContext()); }
                catch (Throwable t) { android.util.Log.w("AlpineTerm", "OpenCode patch startup", t); }
                try {
                    File[] stale = tmpDir.listFiles((directory,name) -> name.startsWith(".bun-"));
                    if (stale != null) for (File f : stale) if (!f.canRead()) f.delete();
                } catch (SecurityException ignored) {}
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    subtitle.setText("Setup failed");
                    status.setText("Setup failed: " + t.getMessage() + "\n\nTap to retry");
                    status.setOnClickListener(v -> {
                        status.setOnClickListener(null);
                        subtitle.setText("Preparing…");
                        status.setText("Preparing Alpine Linux…");
                        prepare();
                    });
                });
            }
        }, "alpine-setup").start();
    }

    private static final int PANEL = AlpineUi.SURFACE, ACCENT = AlpineUi.ICE, BRAND = AlpineUi.PRIMARY, INK = AlpineUi.INK;
    private final java.util.LinkedHashMap<AlpineSession, Integer> shells = new java.util.LinkedHashMap<>();
    private int nextNumber = 1;
    private android.content.SharedPreferences prefs;
    private TextView subtitle;
    private TextView shellCount;
    private android.widget.PopupWindow shellPicker;
    private android.widget.LinearLayout shellList;
    private FrameLayout screen;
    private VScreenFab vscreenFab;
    private boolean wide;
    private static final int PICK_TERMINAL_IMAGE = 828;
    private boolean reopenChat;
    private android.content.Intent pendingIntent;

    private android.graphics.drawable.GradientDrawable shape(int color, int stroke, int radius) {
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(color);
        if (stroke != 0) bg.setStroke(Math.max(1, dp(1)), stroke);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    private android.graphics.drawable.GradientDrawable shape(int color, int radius) {
        return shape(color, 0, radius);
    }

    private android.graphics.drawable.Drawable ripple(int color) {
        return ripple(color, 0);
    }

    private android.graphics.drawable.Drawable ripple(int color, int stroke) {
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x3365caff),
                shape(color, stroke, 10), shape(Color.WHITE, 10));
    }

    private TextView label(String title, int size, int color) {
        TextView v = PhoneUi.regular(new TextView(this));
        v.setSingleLine();
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        v.setText(title);
        PhoneUi.size(v,size);
        v.setTextColor(color);
        return v;
    }

    private void action(LinearLayout bar, int icon, String title, View.OnClickListener listener) {
        android.widget.ImageButton button = new android.widget.ImageButton(this);
        button.setImageResource(icon);
        button.setContentDescription(title);
        button.setTooltipText(title);
        boolean store = icon == R.drawable.store;
        if (store) button.setColorFilter(ACCENT);
        int fill = store ? 0xff12273d : 0xff111b29;
        int stroke = store ? AlpineUi.BORDER_FROST : AlpineUi.BORDER;
        button.setBackground(new android.graphics.drawable.InsetDrawable(
                ripple(fill, stroke), dp(3), dp(5), dp(3), dp(5)));
        button.setPadding(0,0,0,0);
        button.setOnClickListener(listener);
        bar.addView(button, new LinearLayout.LayoutParams(dp(44), dp(48)));
    }

    private void addToolbar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12),0,dp(4),0);
        bar.setBackgroundColor(PANEL);
        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.drawable.peaks);
        bar.addView(logo, dp(32), dp(32));
        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.setPadding(dp(9),0,0,0);
        TextView title = label("Alpine", 18, INK);
        if(PhoneUi.phone(this)) {
            PhoneUi.size(title,15);
            PhoneUi.bold(title);
            bar.setPadding(dp(6),0,dp(2),0);
        } else title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        heading.addView(title);
        subtitle = label("Preparing…", 12, ACCENT);
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        heading.addView(subtitle);
        bar.addView(heading, new LinearLayout.LayoutParams(0,-2,1));
        FrameLayout switcher = new FrameLayout(this);
        switcher.setBackground(ripple(Color.TRANSPARENT));
        switcher.setTooltipText("Switch shells");
        switcher.setOnClickListener(this::showShells);
        shellCount = label("0", 15, ACCENT);
        shellCount.setGravity(Gravity.CENTER);
        shellCount.setIncludeFontPadding(false);
        PhoneUi.bold(shellCount);
        shellCount.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        android.graphics.drawable.GradientDrawable box = shape(0xff102338, 10);
        box.setStroke(dp(1.4f), AlpineUi.CYAN);
        shellCount.setBackground(box);
        switcher.addView(shellCount, new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));
        bar.addView(switcher, dp(40), dp(48));
        action(bar, R.drawable.store, "Package store", v -> StoreActivity.open(this));
        View store = bar.getChildAt(bar.getChildCount() - 1);
        android.widget.ImageButton code = new android.widget.ImageButton(this);
        code.setImageResource(R.drawable.opencode_logo);
        code.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        code.setContentDescription("OpenCode chat");
        code.setTooltipText("OpenCode chat");
        code.setBackground(new android.graphics.drawable.InsetDrawable(
                ripple(0xff102e30, 0xff205053), dp(3), dp(5), dp(3), dp(5)));
        code.setPadding(0,0,0,0);
        code.setOnClickListener(v -> ChatActivity.open(this,session==null?null:session.chatKey));
        bar.addView(code, dp(44), dp(48));
        bar.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            boolean compact = r-l < dp(600);
            store.setVisibility(compact ? View.GONE : View.VISIBLE);
            code.setVisibility(View.VISIBLE);
            logo.setVisibility(PhoneUi.phone(this) && r-l<dp(370)?View.GONE:View.VISIBLE);
            title.setVisibility(View.VISIBLE);
        });
        action(bar, R.drawable.keyboard, "Toggle keyboard", v -> {
            terminal.requestFocus();
            InputMethodManager ime = getSystemService(InputMethodManager.class);
            if (Build.VERSION.SDK_INT >= 30 && layout.getRootWindowInsets() != null)
                keyboard(!layout.getRootWindowInsets().isVisible(WindowInsets.Type.ime()));
            else ime.toggleSoftInput(0,0);
        });
        action(bar, R.drawable.more, "Terminal menu", this::showActions);
        layout.addView(bar, -1, dp(56));
        View divider = new View(this);
        divider.setBackgroundColor(AlpineUi.BORDER);
        layout.addView(divider, -1, Math.max(1,dp(0.8f)));
    }

    private void refreshShells() {
        int count = shells.size();
        shellCount.setText(String.valueOf(count));
        ((View) shellCount.getParent()).setContentDescription("Switch shells, " + count
                + (count == 1 ? " open shell" : " open shells"));
        if (session == null) return;
        subtitle.setText("Shell " + shells.get(session) + (session.isEnded() ? " · Ended" : " · ash"));
        subtitle.setTextColor(session.isEnded() ? 0xffffbc87 : ACCENT);
        if (shellPicker != null && shellPicker.isShowing()) populateShells();
    }

    private void showShells(View anchor) {
        if (!ready || shells.isEmpty() || shellPicker != null) return;
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        shellList = new LinearLayout(this);
        shellList.setOrientation(LinearLayout.VERTICAL);
        shellList.setPadding(dp(6),dp(6),dp(6),dp(6));
        scroll.addView(shellList);
        int width = Math.min(dp(268), layout.getWidth() - dp(16));
        shellPicker = new android.widget.PopupWindow(scroll, width, -2, true);
        android.graphics.drawable.GradientDrawable popBg = shape(AlpineUi.CARD, 16);
        popBg.setStroke(dp(1), AlpineUi.BORDER_FROST);
        shellPicker.setBackgroundDrawable(popBg);
        shellPicker.setElevation(dp(12));
        shellPicker.setOutsideTouchable(true);
        shellPicker.setOnDismissListener(() -> {
            shellPicker = null;
            shellList = null;
        });
        populateShells();
        int available = shellPicker.getMaxAvailableHeight(anchor);
        shellList.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        shellPicker.setHeight(Math.min(available, shellList.getMeasuredHeight()));
        shellPicker.showAsDropDown(anchor,0,0,Gravity.END);
    }

    private void populateShells() {
        shellList.removeAllViews();
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView header = label("Open shells", 13, 0xff94a3b8);
        header.setPadding(dp(12), 0, 0, 0);
        header.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.addView(header, new LinearLayout.LayoutParams(0, dp(40), 1));
        action(headerRow, R.drawable.plus, "New shell", v -> {
            shellPicker.dismiss();
            startSession();
        });
        shellList.addView(headerRow, -1, dp(42));
        for (AlpineSession item : shells.keySet()) {
            boolean active = item == session;
            String name = "Shell " + shells.get(item);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(shape(active ? 0xff152a42 : Color.TRANSPARENT,10));
            TextView choice = label((active ? "✓   " : "     ") + name
                    + (item.isEnded() ? "  ·  Ended" : ""), 15,active ? ACCENT : INK);
            choice.setContentDescription(name + (active ? ", selected" : "") + (item.isEnded() ? ", ended" : ""));
            choice.setSelected(active);
            choice.setGravity(Gravity.CENTER_VERTICAL);
            choice.setPadding(dp(12),0,0,0);
            choice.setBackground(ripple(Color.TRANSPARENT));
            choice.setOnClickListener(v -> {
                shellPicker.dismiss();
                if (item != session) switchTo(item);
            });
            row.addView(choice,new LinearLayout.LayoutParams(0,dp(50),1));
            action(row,R.drawable.close,"Close " + name,v -> {
                shellPicker.dismiss();
                confirmClose(item,false);
            });
            shellList.addView(row,-1,-2);
        }
    }

    private void showActions(View anchor) {
        android.widget.PopupMenu menu = new android.widget.PopupMenu(this, anchor);
        if (layout.getWidth() - layout.getPaddingLeft() - layout.getPaddingRight() < dp(600)) {
            menu.getMenu().add("Settings").setOnMenuItemClickListener(i -> { SettingsActivity.open(this); return true; });
            menu.getMenu().add("Package store").setOnMenuItemClickListener(i -> { StoreActivity.open(this); return true; });
        } else {
            menu.getMenu().add("Settings & Preferences").setOnMenuItemClickListener(i -> { SettingsActivity.open(this); return true; });
        }
        if (session != null) {
            menu.getMenu().add("Jump to bottom").setOnMenuItemClickListener(i -> { terminal.setTopRow(0); return true; });
            menu.getMenu().add("Clear scrollback").setOnMenuItemClickListener(i -> { clearScrollback(); return true; });
            menu.getMenu().add("Restart shell").setOnMenuItemClickListener(i -> { confirmClose(session,true); return true; });
            menu.getMenu().add("Close shell").setOnMenuItemClickListener(i -> { confirmClose(session,false); return true; });
        }
        menu.getMenu().add("Files and storage").setOnMenuItemClickListener(item -> { FilesActivity.open(this); return true; });
        menu.getMenu().add("Project storage").setOnMenuItemClickListener(item -> { ProjectStorage.show(this); return true; });
        menu.show();
    }

    private void applyAwake() {
        layout.setKeepScreenOn(prefs.getBoolean("awake",false));
    }

    private void palette() {
        boolean black = prefs.getBoolean("black",false);
        int bg = black ? Color.BLACK : AlpineUi.BG;
        java.util.Properties colors = new java.util.Properties();
        colors.setProperty("background", black ? "#000000" : "#070b11");
        colors.setProperty("foreground", "#f0f6fc");
        colors.setProperty("cursor", "#38bdf8");
        com.termux.terminal.TerminalColors.COLOR_SCHEME.updateWith(colors);
        screen.setBackgroundColor(bg);
        terminal.setBackgroundColor(bg);
        for (AlpineSession shell : shells.keySet()) {
            shell.getEmulator().mColors.reset(com.termux.terminal.TextStyle.COLOR_INDEX_BACKGROUND);
        }
        terminal.invalidate();
    }

    private void switchTo(AlpineSession target) {
        if (!shells.containsKey(target)) return;
        if (terminal.isSelectingText()) terminal.stopTextSelectionMode();
        clearModifiers();
        session = target;
        terminal.attachSession(target);
        if (terminal.mEmulator != null) terminal.onScreenUpdated();
        terminal.requestFocus();
        refreshShells();
    }

    private void confirmClose(AlpineSession target, boolean restart) {
        if (!shells.containsKey(target)) return;
        Runnable close = () -> {
            if (shells.remove(target) == null) return;
            target.close();
            if (restart) startSession();
            else if (shells.isEmpty()) { session = null; finish(); }
            else if (target == session) switchTo(shells.keySet().iterator().next());
            else refreshShells();
        };
        if (target.isEnded()) { close.run(); return; }
        String action = restart ? "Restart" : "Close";
        new AlertDialog.Builder(this).setTitle(action + " Shell " + shells.get(target) + "?")
                .setMessage("This stops the commands running in this shell.")
                .setNegativeButton("Cancel",null).setPositiveButton(action,(d,w) -> close.run()).show();
    }

    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if (request == PICK_TERMINAL_IMAGE && result == RESULT_OK && data != null) {
            java.util.ArrayList<android.net.Uri> uris = extractImageUris(data);
            if (!uris.isEmpty()) importImagesAndRoute(uris, false);
            return;
        }
        if(request!=ChatActivity.ATTACH || result!=RESULT_OK || data==null)return;
        String key=data.getStringExtra("chat");
        for(AlpineSession shell:shells.keySet()){
            if(!shell.isEnded() && key!=null && key.equals(shell.chatKey)){switchTo(shell);return;}
        }
        if (session != null && !session.isEnded()) { switchTo(session); return; }
        startSession(key,null,data.getStringExtra("dir"));
    }

    private void pickTerminalImage() {
        try {
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(android.content.Intent.CATEGORY_OPENABLE)
                    .setType("image/*")
                    .putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(i, PICK_TERMINAL_IMAGE);
        } catch (Exception e) {
            toast("No image picker installed");
        }
    }

    private void processPendingIntent() {
        android.content.Intent intent = pendingIntent;
        if (intent == null || !ready) return;
        pendingIntent = null;
        if (intent.getBooleanExtra("attach_opencode", false)) {
            if (session != null && !session.isEnded()) {
                switchTo(session);
            } else {
                startSession(intent.getStringExtra("chat"), null, intent.getStringExtra("dir"));
            }
            return;
        }
        String action = intent.getAction();
        if (android.content.Intent.ACTION_SEND.equals(action)
                || android.content.Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            java.util.ArrayList<android.net.Uri> uris = new java.util.ArrayList<>();
            if (android.content.Intent.ACTION_SEND.equals(action)) {
                android.net.Uri single = intent.getParcelableExtra(android.content.Intent.EXTRA_STREAM);
                if (single != null) uris.add(single);
            } else {
                java.util.ArrayList<android.net.Uri> multi = intent.getParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM);
                if (multi != null) uris.addAll(multi);
            }
            if (uris.isEmpty()) uris.addAll(extractImageUris(intent));
            if (!uris.isEmpty()) importImagesAndRoute(uris, true);
        }
    }

    private static java.util.ArrayList<android.net.Uri> extractImageUris(android.content.Intent data) {
        java.util.ArrayList<android.net.Uri> uris = new java.util.ArrayList<>();
        if (data == null) return uris;
        if (data.getClipData() != null) {
            ClipData cd = data.getClipData();
            for (int i = 0; i < cd.getItemCount(); i++) {
                android.net.Uri u = cd.getItemAt(i).getUri();
                if (u != null) uris.add(u);
            }
        }
        if (uris.isEmpty() && data.getData() != null) uris.add(data.getData());
        return uris;
    }

    private void importImagesAndRoute(java.util.ArrayList<android.net.Uri> uris, boolean askRoute) {
        toast("Importing image" + (uris.size() > 1 ? "s" : "") + "…");
        new Thread(() -> {
            java.util.ArrayList<String> paths = new java.util.ArrayList<>();
            for (android.net.Uri u : uris) {
                try {
                    String p = OpenCodeBridge.importImageUri(getApplicationContext(), u);
                    if (p != null) paths.add(p);
                } catch (Exception ignored) {}
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (paths.isEmpty()) {
                    toast("Could not import image");
                    return;
                }
                if (!askRoute) {
                    insertPathsIntoShell(paths);
                    return;
                }
                new AlertDialog.Builder(this)
                        .setTitle("Image saved to " + paths.get(0))
                        .setItems(new String[]{
                                "Send to OpenCode Chat UI",
                                "Insert path into Terminal"
                        }, (d, which) -> {
                            if (which == 0) {
                                android.content.Intent i = new android.content.Intent(this, ChatActivity.class)
                                        .putExtra("chat", session == null ? null : session.chatKey)
                                        .putStringArrayListExtra("pre_files", paths);
                                startActivityForResult(i, ChatActivity.ATTACH);
                            } else {
                                insertPathsIntoShell(paths);
                            }
                        })
                        .show();
            });
        }, "alpine-img-import").start();
    }

    private void insertPathsIntoShell(java.util.ArrayList<String> paths) {
        if (session == null || session.isEnded()) {
            toast("Saved: " + String.join(" ", paths));
            return;
        }
        String text = String.join(" ", paths);
        session.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8), 0, text.length());
        toast("Inserted: " + text);
    }

    private void startSession() {startSession(null,null,null);}

    private void startSession(String key,String oc,String dir) {
        if (!ready) return;
        if (shells.size() >= 6) { toast("Close a shell before opening another."); return; }
        AlpineSession added = new AlpineSession(this, this, (ended, code) -> {
            if (shells.containsKey(ended)) refreshShells();
        });
        added.chatKey=key;
        added.openCodeId=oc;
        added.projectDir=dir;
        shells.put(added,nextNumber++);
        switchTo(added);
        added.start();
        if (prefs.getBoolean("keyboard",true)) terminal.post(() -> keyboard(true));
    }

    private void restartSession() {
        if (session != null) confirmClose(session,true);
    }

    private void buildKeys() {
        keyRows.removeAllViews();
        keyRows.setVisibility(prefs.getBoolean("keys",true) ? View.VISIBLE : View.GONE);
        String keys = wide ? KEYS.replace('\n',' ') : KEYS;
        for (String line : keys.split("\n")) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);
            row.setGravity(Gravity.CENTER_VERTICAL);
            for (String key : line.trim().split("\\s+")) {
                TextView view = PhoneUi.regular(new TextView(this));
                view.setTag(key);
                view.setContentDescription(key);
                view.setText(key.equals("UP") ? "↑" : key.equals("DOWN") ? "↓"
                        : key.equals("LEFT") ? "←" : key.equals("RIGHT") ? "→"
                        : key.equals("TAB") ? "↹" : key.equals("BACKSPACE") ? "⌫"
                        : key.equals("ENTER") ? "⏎" : key);
                view.setGravity(Gravity.CENTER);
                view.setIncludeFontPadding(false);
                view.setPadding(dp(2), 0, dp(2), 0);
                view.setTextColor(key.equals("ENTER") ? PANEL : INK);
                PhoneUi.size(view,13);
                view.setSingleLine();
                view.setHorizontallyScrolling(false);
                view.setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, android.util.TypedValue.COMPLEX_UNIT_DIP);
                if(!PhoneUi.phone(this)) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                view.setOnClickListener(v -> pressKey(key));
                LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, dp(42), 1);
                cell.setMargins(dp(2), dp(2), dp(2), dp(2));
                row.addView(view, cell);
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
                boolean accent = lit || "ENTER".equals(tag);
                view.setSelected(lit);
                ((TextView)view).setTextColor(accent ? 0xffffffff : INK);
                boolean arrow = "UP".equals(tag) || "DOWN".equals(tag)
                        || "LEFT".equals(tag) || "RIGHT".equals(tag);
                if (arrow) ((TextView)view).setTextColor(ACCENT);
                if (accent) {
                    view.setBackground(new android.graphics.drawable.RippleDrawable(
                            android.content.res.ColorStateList.valueOf(0x33ffffff),
                            AlpineUi.primaryGradient(this, 10), shape(Color.WHITE, 10)));
                } else {
                    view.setBackground(ripple(arrow ? 0xff102438 : AlpineUi.CARD,
                            arrow ? 0xff23476b : AlpineUi.BORDER));
                }
            }
        }
    }

    private void clearModifiers() {
        if (!ctrl && !alt && !shift) return;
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
        ClipData clip = cm == null ? null : cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            toast("Clipboard is empty");
            return;
        }
        for (int i = 0; i < clip.getItemCount(); i++) {
            android.net.Uri uri = clip.getItemAt(i).getUri();
            if (uri != null) {
                String mime = getContentResolver().getType(uri);
                boolean looksImg = (mime != null && mime.startsWith("image/"))
                        || (clip.getDescription() != null && clip.getDescription().hasMimeType("image/*"));
                if (looksImg) {
                    new Thread(() -> {
                        try {
                            String path = OpenCodeBridge.importImageUri(getApplicationContext(), uri);
                            runOnUiThread(() -> {
                                if (!isFinishing() && !isDestroyed() && session != null && !session.isEnded()) {
                                    byte[] raw = path.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                                    session.write(raw, 0, raw.length);
                                    toast("Image pasted: " + path);
                                }
                            });
                        } catch (Exception e) {
                            runOnUiThread(() -> toast("Image paste failed: " + e.getMessage()));
                        }
                    }, "clip-img-paste").start();
                    return;
                }
            }
        }
        if (clip.getItemAt(0).getText() == null) {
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
        prefs.edit().putInt("size",fontSize).apply();
        terminal.setTextSize(dp(fontSize));
        terminal.invalidate();
    }

    @Override
    public void onBackPressed() {
        if (terminal == null) { finish(); return; }
        if (terminal.isSelectingText()) {
            terminal.stopTextSelectionMode();
        } else {
            moveTaskToBack(true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppUpdates.check(this,false);
        if (prefs != null) {
            int latestSize = prefs.getInt("size", fontSize);
            if (latestSize != fontSize) setTextSizeSp(latestSize);
            buildKeys();
            palette();
            applyAwake();
        }
        if (vscreenFab != null) vscreenFab.onResume();
        if (ready && AlpineMcpServer.get(this).enabled() && !AlpineMcpServer.get(this).isRunning()) {
            final android.content.Context app = getApplicationContext();
            new Thread(() -> {
                if (OpenCodePatch.isInstalled(app)) AlpineMcpServer.get(app).syncConfig(app);
            }, "alpine-mcp-resume").start();
        }
    }

    @Override
    protected void onPause() {
        if (vscreenFab != null) vscreenFab.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (shellPicker != null) shellPicker.dismiss();
        if (terminal != null) terminal.stopTextSelectionMode();
        for (AlpineSession item : shells.keySet()) item.close();
        shells.clear();
        if (terminal != null && !isChangingConfigurations() && SessionService.turn==null) OpenCodeBridge.shutdown();
        super.onDestroy();
    }

    @Override public void onContextMenuClosed(android.view.Menu menu) {
        super.onContextMenuClosed(menu);
        if (terminal != null) terminal.onContextMenuClosed(menu);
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
        // TerminalEmulator.reset sends a color callback during its constructor,
        // before TerminalSession can assign the emulator field.
        com.termux.terminal.TerminalEmulator emulator = changedSession.getEmulator();
        if (emulator == null) return;
        if (terminal != null && terminal.mTermSession == changedSession) terminal.onScreenUpdated();
        else emulator.clearScrollCounter();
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
