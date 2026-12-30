package dev.aiwolfie.alpineterm;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Grouped Settings & Preferences hub styled like modern dark preference sheets:
 * Terminal appearance, OpenCode & AI controls, Virtual screen, and Workspace tools.
 */
public final class SettingsActivity extends Activity {
    private static final int BG = AlpineUi.BG;
    private static final int CARD = AlpineUi.CARD;
    private static final int BORDER = AlpineUi.BORDER;
    private static final int INK = AlpineUi.INK;
    private static final int MUTED = AlpineUi.MUTED;
    private static final int ACCENT = AlpineUi.PRIMARY;
    private static final int BLUE = AlpineUi.ICE;
    private static final int GREEN = AlpineUi.GREEN;
    private static final int AMBER = AlpineUi.AMBER;

    private SharedPreferences prefs;
    private VScreenFab vscreenFab;
    private TextView opencodeBadge, opencodeDot;
    private TextView vscreenBadge, vscreenDot;
    private TextView mcpBadge, mcpDot;
    private TextView sizeReadout;

    static void open(Activity activity) {
        activity.startActivity(new Intent(activity, SettingsActivity.class));
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable roundShape(int fill, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private RippleDrawable rowRipple() {
        return new RippleDrawable(
                ColorStateList.valueOf(0x2865caff),
                null,
                roundShape(Color.WHITE, 0, 12));
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(roundShape(CARD, BORDER, 16));
        c.setPadding(dp(4), dp(4), dp(4), dp(4));
        return c;
    }

    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        ProjectStorage.result(this,code,null);
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(0xff19273a);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.7f)));
        lp.setMargins(dp(56), 0, dp(12), 0);
        v.setLayoutParams(lp);
        return v;
    }

    private View badgeIcon(String glyph, int tintBg, int tintFg) {
        if ("OC".equals(glyph)) {
            android.widget.ImageView mark = new android.widget.ImageView(this);
            mark.setBackground(roundShape(tintBg, 0, 10));
            mark.setImageResource(R.drawable.opencode_logo);
            mark.setScaleType(android.widget.ImageView.ScaleType.CENTER);
            mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            return mark;
        }
        TextView icon = PhoneUi.regular(new TextView(this));
        icon.setText(glyph);
        PhoneUi.size(icon,14);
        icon.setTextColor(tintFg);
        PhoneUi.bold(icon);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(roundShape(tintBg, 0, 10));
        return icon;
    }

    private TextView[] navRow(LinearLayout group, String glyph, int badgeBg, int badgeFg,
                              String title, Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(rowRipple());
        row.setClickable(true);
        row.setFocusable(true);
        row.setPadding(dp(12), dp(12), dp(12), dp(12));
        row.setOnClickListener(v -> onClick.run());

        row.addView(badgeIcon(glyph, badgeBg, badgeFg), dp(34), dp(34));

        TextView titleView = PhoneUi.regular(new TextView(this));
        titleView.setText(title);
        PhoneUi.size(titleView,15);
        titleView.setTextColor(INK);
        titleView.setPadding(dp(12), 0, dp(8), 0);
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(titleView);
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));

        TextView dot = PhoneUi.regular(new TextView(this));
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(Color.TRANSPARENT);
        dot.setBackground(dotBg);
        dot.setVisibility(View.GONE);
        LinearLayout detail = new LinearLayout(this);
        detail.setGravity(Gravity.CENTER_VERTICAL);
        detail.setPadding(dp(12), dp(2), 0, 0);
        detail.addView(dot, dp(7), dp(7));

        TextView status = PhoneUi.regular(new TextView(this));
        PhoneUi.size(status,13);
        status.setTextColor(MUTED);
        status.setPadding(dp(6), 0, dp(8), 0);
        detail.addView(status, -2, -2);
        labels.addView(detail);
        detail.setVisibility(View.GONE);

        android.widget.ImageView chevron = new android.widget.ImageView(this);
        chevron.setImageResource(R.drawable.ui_chevron);
        chevron.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        row.addView(chevron, dp(18), dp(18));

        group.addView(row, -1, -2);
        return new TextView[]{dot, status};
    }

    private void switchRow(LinearLayout group, String glyph, int badgeBg, int badgeFg,
                           String title, String key, boolean def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));

        row.addView(badgeIcon(glyph, badgeBg, badgeFg), dp(34), dp(34));

        TextView titleView = PhoneUi.regular(new TextView(this));
        titleView.setText(title);
        PhoneUi.size(titleView,15);
        titleView.setTextColor(INK);
        titleView.setPadding(dp(12), 0, dp(8), 0);
        row.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1));

        Switch sw = new Switch(this);
        AlpineUi.styleSwitch(sw);
        sw.setChecked(prefs.getBoolean(key, def));
        sw.setOnCheckedChangeListener((b, checked) -> prefs.edit().putBoolean(key, checked).apply());
        row.addView(sw, -2, -2);

        group.addView(row, -1, -2);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("terminal", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        setContentView(root);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(AlpineUi.SURFACE);
        bar.setPadding(dp(6), dp(4), dp(14), dp(4));
        root.addView(bar, -1, dp(56));

        TextView back = PhoneUi.regular(new TextView(this));
        Controls.back(back);
        back.setOnClickListener(v -> finish());
        bar.addView(back, dp(48), -1);

        TextView title = PhoneUi.regular(new TextView(this));
        title.setText("Settings");
        PhoneUi.size(title,PhoneUi.phone(this)?17:19);
        title.setTextColor(INK);
        PhoneUi.bold(title);
        title.setPadding(dp(6), 0, 0, 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

        TextView done = PhoneUi.regular(new TextView(this));
        done.setText("Done");
        PhoneUi.size(done,14);
        done.setTextColor(BLUE);
        PhoneUi.bold(done);
        done.setPadding(dp(12), dp(8), dp(8), dp(8));
        done.setClickable(true);
        done.setOnClickListener(v -> finish());
        if(!PhoneUi.phone(this)) bar.addView(done, -2, -2);

        root.addView(AlpineUi.hairline(this, 0));

        ScrollView scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(12), dp(14), dp(32));
        scroll.addView(content);

        // Alpine Frost Hero Banner
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setBackground(AlpineUi.heroGradient(this, 18));
        hero.setPadding(dp(14), dp(14), dp(14), dp(14));
        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.drawable.peaks);
        hero.addView(logo, dp(36), dp(36));
        LinearLayout heroTxt = new LinearLayout(this);
        heroTxt.setOrientation(LinearLayout.VERTICAL);
        heroTxt.setPadding(dp(12), 0, 0, 0);
        TextView hTitle = AlpineUi.label(this, "Alpine Terminal", 16, INK);
        PhoneUi.bold(hTitle);
        heroTxt.addView(hTitle);
        heroTxt.addView(AlpineUi.label(this, "PRoot workspace · v" + installedVersion() + " · ARM64", 12, MUTED));
        hero.addView(heroTxt, new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(hero, -1, -2);

        content.addView(AlpineUi.eyebrow(this, "AI & Automation"));

        // Card 1: AI & OpenCode
        LinearLayout aiCard = card();
        content.addView(aiCard, cardLp(0));
        TextView[] oc = navRow(aiCard, "OC", 0xff12273d, BLUE,
                "OpenCode", () -> OpenCodePatchActivity.open(this));
        opencodeDot = oc[0];
        opencodeBadge = oc[1];
        aiCard.addView(divider());

        navRow(aiCard,"MD",0xff16263b,BLUE,"Global Context",()->GlobalContextActivity.open(this));
        aiCard.addView(divider());
        TextView[] vs = navRow(aiCard, "▶", 0xff122c27, GREEN,
                "Virtual screen", () -> VScreenOverlay.show(this, this::refreshStatuses));
        vscreenDot = vs[0];
        vscreenBadge = vs[1];
        aiCard.addView(divider());

        TextView[] mcp = navRow(aiCard, "⚡", 0xff16263b, AlpineUi.CYAN,
                "MCP servers", () -> McpServersActivity.open(this));
        mcpDot = mcp[0];
        mcpBadge = mcp[1];

        content.addView(AlpineUi.eyebrow(this, "Terminal Appearance"));

        // Card 2: Terminal
        LinearLayout termCard = card();
        content.addView(termCard, cardLp(0));

        LinearLayout sizeRow = new LinearLayout(this);
        sizeRow.setOrientation(LinearLayout.VERTICAL);
        sizeRow.setPadding(dp(12), dp(12), dp(12), dp(6));
        int currentSize = prefs.getInt("size", AlpineUi.defaultFont(this));
        sizeReadout = PhoneUi.regular(new TextView(this));
        sizeReadout.setText("Terminal text size · " + currentSize + " dp");
        PhoneUi.size(sizeReadout,14);
        sizeReadout.setTextColor(INK);
        sizeRow.addView(sizeReadout, -1, -2);
        TextView preview = AlpineUi.label(this, "~ $ echo Alpine", currentSize, AlpineUi.TEAL);
        preview.setTypeface(Typeface.MONOSPACE);
        preview.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(currentSize));
        preview.setBackground(roundShape(AlpineUi.FIELD, BORDER, 10));
        preview.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams sample = new LinearLayout.LayoutParams(-1, -2);
        sample.topMargin = dp(10);
        sizeRow.addView(preview, sample);
        SeekBar slider = new SeekBar(this);
        slider.setMin(8);
        slider.setMax(34);
        slider.setProgress(currentSize);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int val, boolean user) {
                if (user) {
                    prefs.edit().putInt("size", val).apply();
                    preview.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(val));
                    sizeReadout.setText("Terminal text size · " + val + " dp");
                }
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        sizeRow.addView(slider, -1, dp(42));
        termCard.addView(sizeRow, -1, -2);
        termCard.addView(divider());

        switchRow(termCard, "⌨", 0xff1c2940, BLUE, "Shortcut keys", "keys", true);
        termCard.addView(divider());
        switchRow(termCard, "⎆", 0xff1c2940, BLUE, "Show keyboard on launch", "keyboard", true);
        termCard.addView(divider());
        switchRow(termCard, "◐", 0xff22253f, 0xffa78bfa, "Pure black background", "black", false);
        termCard.addView(divider());
        switchRow(termCard, "☀", 0xff2c2416, AMBER, "Keep screen awake", "awake", false);

        content.addView(AlpineUi.eyebrow(this, "Workspace & Tools"));

        // Card 3: Workspace & Tools
        LinearLayout toolsCard = card();
        content.addView(toolsCard, cardLp(0));
        navRow(toolsCard, "⊞", 0xff1a2b3c, BLUE, "Package store", () -> StoreActivity.open(this));
        toolsCard.addView(divider());
        navRow(toolsCard, "▤", 0xff2d2518, AMBER, "Files and storage", () -> FilesActivity.open(this));
        toolsCard.addView(divider());
        navRow(toolsCard, "◈", 0xff162d26, GREEN, "Project storage", () -> ProjectStorage.show(this));
        toolsCard.addView(divider());
        navRow(toolsCard, "⚑", 0xff2a1e2e, 0xfff472b6, "Notification settings", () ->
                startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));
        toolsCard.addView(divider());
        navRow(toolsCard, "◫", 0xff22253f, MUTED, "Classic layout", () ->
                new AlertDialog.Builder(this)
                        .setTitle("Switch to Classic?")
                        .setMessage("This closes all active shells. Files stay in Alpine.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Switch", (d, w) -> Recovery.open(this, false))
                        .show());

        content.addView(AlpineUi.eyebrow(this, "About & updates"));
        LinearLayout about = card();
        content.addView(about, cardLp(0));
        String owner = getString(R.string.github_owner);
        if (owner.isEmpty()) owner = getSharedPreferences("release", MODE_PRIVATE).getString("owner", "");
        final String profile = owner;
        TextView[] updates = navRow(about, "↻", 0xff12273d, BLUE, "Check for updates",
                () -> AppUpdates.check(this,true));
        showDetail(updates, "Automatic checks every 12 hours while using the app");
        about.addView(divider());
        TextView[] github = navRow(about, "GH", 0xff22253f, INK, "Developer on GitHub",
                () -> openGitHub(profile, ""));
        showDetail(github, profile.isEmpty() ? "Set GitHub username" : "@" + profile);
        if (getString(R.string.github_owner).isEmpty() && !profile.isEmpty()) {
            about.getChildAt(about.getChildCount()-1).setOnLongClickListener(v -> {
                openGitHub("", "");
                return true;
            });
        }

        TextView footer = PhoneUi.regular(new TextView(this));
        footer.setText("Alpine Terminal " + installedVersion() + "  ·  ARM64  ·  PRoot");
        PhoneUi.size(footer,12);
        footer.setTextColor(0xff64748b);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(18), 0, 0);
        content.addView(footer, -1, -2);

        vscreenFab = VScreenFab.attach(this);
    }

    private String installedVersion() {
        try {
            android.content.pm.PackageInfo info=getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName;
        }
        catch (android.content.pm.PackageManager.NameNotFoundException missing) { return "unknown"; }
    }

    private void showDetail(TextView[] row, String detail) {
        row[1].setText(detail);
        row[1].setPadding(0, 0, 0, 0);
        ((View)row[1].getParent()).setVisibility(View.VISIBLE);
    }

    private void openGitHub(String owner, String path) {
        if (owner.isEmpty()) {
            android.widget.EditText name = new android.widget.EditText(this);
            name.setHint("GitHub username");
            name.setSingleLine();
            new AlertDialog.Builder(this).setTitle("AlpineTerm repository owner")
                    .setView(name).setNegativeButton("Cancel", null)
                    .setPositiveButton("Save", (d, w) -> {
                        String value = name.getText().toString().trim();
                        if (!value.matches("[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,37}[a-zA-Z0-9])?")) {
                            android.widget.Toast.makeText(this, "Invalid GitHub username", 1).show();
                            return;
                        }
                        getSharedPreferences("release", MODE_PRIVATE).edit().putString("owner", value).apply();
                        recreate();
                    }).show();
            return;
        }
        android.net.Uri url = android.net.Uri.parse("https://github.com/" + owner + path);
        try { startActivity(new Intent(Intent.ACTION_VIEW, url)); }
        catch (android.content.ActivityNotFoundException missing) {
            new AlertDialog.Builder(this).setTitle("Open in a browser").setMessage(url.toString())
                    .setPositiveButton("Copy link", (d,w) -> getSystemService(android.content.ClipboardManager.class)
                            .setPrimaryClip(android.content.ClipData.newPlainText("GitHub",url.toString())))
                    .setNegativeButton("Close", null).show();
        }
    }

    private LinearLayout.LayoutParams cardLp(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private void setStatus(TextView dot, TextView label, String text, int color, boolean showDot) {
        label.setText(text);
        ((View) label.getParent()).setVisibility(View.VISIBLE);
        label.setTextColor(showDot ? color : MUTED);
        if (showDot) {
            ((GradientDrawable) dot.getBackground()).setColor(color);
            dot.setVisibility(View.VISIBLE);
        } else {
            dot.setVisibility(View.GONE);
        }
    }

    private void refreshStatuses() {
        boolean installed = OpenCodePatch.isInstalled(this);
        boolean applied = OpenCodePatch.isApplied(this);
        if (!installed) {
            setStatus(opencodeDot, opencodeBadge, "Not installed", AMBER, true);
        } else if (applied) {
            setStatus(opencodeDot, opencodeBadge, "Ready", GREEN, true);
        } else {
            setStatus(opencodeDot, opencodeBadge, "Needs patch", AMBER, true);
        }

        VScreenManager vs = VScreenManager.get(this);
        VScreenManager.State s = vs.state();
        if (s.running()) {
            setStatus(vscreenDot, vscreenBadge, "Display " + s.displayId, GREEN, true);
        } else if (vs.isEnabled()) {
            setStatus(vscreenDot, vscreenBadge, "On", BLUE, true);
        } else {
            setStatus(vscreenDot, vscreenBadge, "Off", MUTED, false);
        }

        AlpineMcpServer mcp = AlpineMcpServer.get(this);
        int activeCustom = AlpineMcpServer.listCustomServers(this).size();
        int totalActive = (mcp.enabled() ? 1 : 0) + (mcp.analyzerEnabled() ? 1 : 0) + activeCustom;
        int builtinTools = (mcp.enabled() ? AlpineMcpServer.TOOL_COUNT : 0)
                + (mcp.analyzerEnabled() ? AlpineMcpServer.ANALYZER_TOOL_COUNT : 0);
        if (totalActive == 0) {
            setStatus(mcpDot, mcpBadge, "Off", MUTED, false);
        } else if (builtinTools > 0 && activeCustom == 0) {
            setStatus(mcpDot, mcpBadge, builtinTools + " tools", GREEN, true);
        } else {
            setStatus(mcpDot, mcpBadge, totalActive + " active", GREEN, true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppUpdates.check(this,false);
        refreshStatuses();
        if (vscreenFab != null) vscreenFab.onResume();
    }

    @Override
    protected void onPause() {
        if (vscreenFab != null) vscreenFab.onPause();
        super.onPause();
    }
}
