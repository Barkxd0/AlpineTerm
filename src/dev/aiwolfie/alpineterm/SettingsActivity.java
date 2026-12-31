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
    private TextView[] contextRow,reaRow;
    private final Runnable reaTick=()->{
        if(ReaSettingsActivity.activeStage()==null)refreshServers();
        else showReaStatus();
    };
    private boolean reaEnabled;
    private void showReaStatus(){
        TextView label=reaRow[1];
        label.removeCallbacks(reaTick);
        String progress=ReaSettingsActivity.activeStage();
        if(progress!=null){
            if(!progress.contentEquals(label.getText()))setStatus(reaRow[0],label,progress,BLUE,true);
            label.postDelayed(reaTick,750);
        }else{
            setStatus(reaRow[0],label,reaEnabled?"Enabled in OpenCode":"Setup and inspection tools",
                    reaEnabled?GREEN:MUTED,reaEnabled);
        }
    }
    private final ServerStatus servers=new ServerStatus();
    private android.widget.EditText search;
    private ScrollView scroll;
    private int previousScroll;
    private final java.util.Map<View,String> titles=new java.util.HashMap<>();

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
                ColorStateList.valueOf(0x2876e3cf),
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
        v.setBackgroundColor(0xff24353c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.7f)));
        lp.setMargins(dp(56), 0, dp(12), 0);
        v.setLayoutParams(lp);
        return v;
    }

    private View badgeIcon(int icon, int tintBg, int tintFg) {
        android.widget.ImageView mark = new android.widget.ImageView(this);
        mark.setBackground(roundShape(tintBg, 0, 11));
        mark.setImageResource(icon);
        if (icon != R.drawable.opencode_logo) mark.setColorFilter(tintFg);
        mark.setPadding(dp(7),dp(7),dp(7),dp(7));
        mark.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return mark;
    }

    private TextView[] navRow(LinearLayout group, int icon, int badgeBg, int badgeFg,
                              String title, Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(rowRipple());
        row.setClickable(true);
        row.setFocusable(true);
        row.setPadding(dp(12), dp(12), dp(12), dp(12));
        row.setOnClickListener(v -> onClick.run());

        row.addView(badgeIcon(icon, badgeBg, badgeFg), dp(34), dp(34));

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

        titles.put(row,title);
        group.addView(row, -1, -2);
        return new TextView[]{dot, status};
    }

    private void switchRow(LinearLayout group, int icon, int badgeBg, int badgeFg,
                           String title, String key, boolean def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));

        row.addView(badgeIcon(icon, badgeBg, badgeFg), dp(34), dp(34));

        TextView titleView = PhoneUi.regular(new TextView(this));
        titleView.setText(title);
        PhoneUi.size(titleView,15);
        titleView.setTextColor(INK);
        titleView.setPadding(dp(12), 0, dp(8), 0);
        row.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1));

        Switch sw = new Switch(this);
        AlpineUi.styleSwitch(sw);
        sw.setContentDescription(title);
        row.setBackground(rowRipple());
        row.setOnClickListener(v->sw.performClick());
        row.setFocusable(true);
        sw.setChecked(prefs.getBoolean(key, def));
        sw.setOnCheckedChangeListener((b, checked) -> prefs.edit().putBoolean(key, checked).apply());
        row.addView(sw, -2, -2);

        titles.put(row,title);
        group.addView(row, -1, -2);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("terminal", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFocusableInTouchMode(true);
        root.requestFocus();
        setContentView(root);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(AlpineUi.SURFACE);
        bar.setPadding(dp(6), dp(4), dp(14), dp(4));
        root.addView(bar, -1, dp(56));

        Controls.addBack(this,bar);

        TextView title = PhoneUi.regular(new TextView(this));
        title.setText("Settings");
        PhoneUi.size(title,PhoneUi.phone(this)?17:19);
        title.setTextColor(INK);
        PhoneUi.bold(title);
        title.setPadding(dp(6), 0, 0, 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

        TextView version=AlpineUi.label(this,"v"+Recovery.installedVersion(this),12,BLUE);
        version.setBackground(roundShape(0xff18353a,0,12));
        version.setPadding(dp(10),dp(5),dp(10),dp(5));
        bar.addView(version,-2,-2);
        LinearLayout top=AlpineUi.readingColumn(this,680,14);
        top.setPadding(dp(14),dp(10),dp(14),dp(2));
        root.addView(top,-1,-2);
        LinearLayout field=new LinearLayout(this);
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setBackground(roundShape(AlpineUi.SURFACE,BORDER,15));
        field.setPadding(dp(14),0,0,0);
        android.widget.ImageView glass=new android.widget.ImageView(this);
        glass.setImageResource(R.drawable.ui_search);
        glass.setColorFilter(MUTED);
        field.addView(glass,dp(20),dp(20));
        search=PhoneUi.regular(new android.widget.EditText(this));
        search.setSingleLine(true);
        search.setHint("Search settings");
        search.setTextColor(INK);
        search.setHintTextColor(MUTED);
        search.setBackground(null);
        search.setPadding(dp(10),dp(6),dp(6),dp(6));
        search.setMinHeight(dp(48));
        PhoneUi.size(search,15);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setOnEditorActionListener((v,action,event)->{hideKeyboard();return true;});
        search.setOnFocusChangeListener((v,focused)->field.setBackground(roundShape(AlpineUi.SURFACE,focused?BLUE:BORDER,15)));
        field.addView(search,new LinearLayout.LayoutParams(0,-2,1));
        android.widget.ImageButton clear=new android.widget.ImageButton(this);
        clear.setImageResource(R.drawable.close);
        clear.setColorFilter(BLUE);
        clear.setContentDescription("Clear search");
        clear.setBackground(rowRipple());
        clear.setVisibility(View.GONE);
        clear.setOnClickListener(v->search.setText(""));
        field.addView(clear,dp(48),dp(48));
        top.addView(field,-1,-2);

        scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout content = AlpineUi.readingColumn(this, 680, 14);
        content.setPadding(dp(14), 0, dp(14), dp(32));
        scroll.addView(content,-1,-2);
        content.addView(AlpineUi.eyebrow(this, "AI & Automation"));

        // Card 1: AI & OpenCode
        LinearLayout aiCard = card();
        content.addView(aiCard, cardLp(0));
        TextView[] oc = navRow(aiCard, R.drawable.opencode_logo, 0xff18353a, BLUE,
                "OpenCode", () -> OpenCodePatchActivity.open(this));
        opencodeDot = oc[0];
        opencodeBadge = oc[1];
        aiCard.addView(divider());

        contextRow=navRow(aiCard,R.drawable.chat_doc,0xff1c323a,BLUE,"Global Context",()->GlobalContextActivity.open(this));
        aiCard.addView(divider());
        TextView[] vs = navRow(aiCard, R.drawable.vscreen_video, 0xff122c27, GREEN,
                "Virtual screen", () -> VScreenOverlay.show(this, this::refreshStatuses));
        vscreenDot = vs[0];
        vscreenBadge = vs[1];
        aiCard.addView(divider());

        TextView[] mcp = navRow(aiCard, R.drawable.pref_nodes, 0xff1c323a, AlpineUi.CYAN,
                "MCP servers", () -> McpServersActivity.open(this));
        mcpDot = mcp[0];
        mcpBadge = mcp[1];
        aiCard.addView(divider());
        reaRow=navRow(aiCard,R.drawable.rea_package,0xff27233c,0xffbcadff,
                "REA · Reverse Engineering",()->ReaSettingsActivity.open(this));

        content.addView(AlpineUi.eyebrow(this, "Terminal Appearance"));

        // Card 2: Terminal
        LinearLayout termCard = card();
        content.addView(termCard, cardLp(0));

        LinearLayout sizeRow = new LinearLayout(this);
        sizeRow.setOrientation(LinearLayout.VERTICAL);
        sizeRow.setPadding(dp(12), dp(2), dp(12), dp(6));
        int currentSize = prefs.getInt("size", AlpineUi.defaultFont(this));
        sizeReadout = PhoneUi.regular(new TextView(this));
        sizeReadout.setText("Terminal text size · " + currentSize + " dp");
        PhoneUi.size(sizeReadout,14);
        sizeReadout.setTextColor(INK);
        titles.put(sizeRow,"Terminal text size");
        LinearLayout sizeHeader=new LinearLayout(this);
        sizeHeader.setGravity(Gravity.CENTER_VERTICAL);
        sizeHeader.addView(sizeReadout,new LinearLayout.LayoutParams(0,-2,1));
        TextView reset=AlpineUi.label(this,"Reset",13,BLUE);
        reset.setContentDescription("Reset terminal text size");
        reset.setPadding(dp(12),0,dp(12),0);
        reset.setBackground(rowRipple());
        sizeHeader.addView(reset,-2,dp(48));
        sizeRow.addView(sizeHeader,-1,-2);
        TextView preview = AlpineUi.label(this, "~ $ echo Alpine", currentSize, AlpineUi.TEAL);
        preview.setTypeface(getResources().getFont(R.font.terminal_mono));
        preview.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(currentSize));
        preview.setBackground(roundShape(AlpineUi.FIELD, BORDER, 10));
        preview.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams sample = new LinearLayout.LayoutParams(-1, -2);
        sample.topMargin = 0;
        sizeRow.addView(preview, sample);
        SeekBar slider = new SeekBar(this);
        slider.setContentDescription("Terminal text size");
        slider.setProgressTintList(ColorStateList.valueOf(BLUE));
        slider.setThumbTintList(ColorStateList.valueOf(BLUE));
        reset.setOnClickListener(v->slider.setProgress(AlpineUi.defaultFont(this)));
        slider.setMin(8);
        slider.setMax(34);
        slider.setProgress(currentSize);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int val, boolean user) {
                if (val!=prefs.getInt("size",AlpineUi.defaultFont(SettingsActivity.this))) {
                    prefs.edit().putInt("size", val).apply();
                    preview.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(val));
                    sizeReadout.setText("Terminal text size · " + val + " dp");
                }
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        sizeRow.addView(slider, -1, dp(48));
        termCard.addView(sizeRow, -1, -2);
        termCard.addView(divider());

        switchRow(termCard, R.drawable.keyboard, 0xff1c3137, BLUE, "Shortcut keys", "keys", true);
        termCard.addView(divider());
        switchRow(termCard, R.drawable.key_enter, 0xff1c3137, BLUE, "Show keyboard on launch", "keyboard", true);
        termCard.addView(divider());
        switchRow(termCard, R.drawable.pref_moon, 0xff22253f, 0xffa78bfa, "Pure black background", "black", false);
        termCard.addView(divider());
        switchRow(termCard, R.drawable.pref_sun, 0xff2c2416, AMBER, "Keep screen awake", "awake", false);

        content.addView(AlpineUi.eyebrow(this, "Workspace & Tools"));

        // Card 3: Workspace & Tools
        LinearLayout toolsCard = card();
        content.addView(toolsCard, cardLp(0));
        navRow(toolsCard, R.drawable.store, 0xff1a2b3c, BLUE, "Package store", () -> StoreActivity.open(this));
        toolsCard.addView(divider());
        navRow(toolsCard, R.drawable.chat_folder, 0xff2d2518, AMBER, "Files and storage", () -> FilesActivity.open(this));
        toolsCard.addView(divider());
        navRow(toolsCard, R.drawable.pref_drive, 0xff162d26, GREEN, "Project storage", () -> ProjectStorage.show(this));
        toolsCard.addView(divider());
        navRow(toolsCard, R.drawable.pref_bell, 0xff2a1e2e, 0xfff472b6, "Notification settings", () ->
                startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));
        toolsCard.addView(divider());
        navRow(toolsCard, R.drawable.pref_layout, 0xff22253f, MUTED, "Classic layout", () ->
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
        TextView[] updates = navRow(about, R.drawable.ui_refresh, 0xff18353a, BLUE, "Check for updates",
                () -> AppUpdates.check(this,true));
        showDetail(updates, "Checks every 12 hours while you use the app");
        about.addView(divider());
        TextView[] github = navRow(about, R.drawable.chat_web, 0xff22253f, INK, "Developer on GitHub",
                () -> openGitHub(profile, ""));
        showDetail(github, profile.isEmpty() ? "Set GitHub username" : "@" + profile);
        if (getString(R.string.github_owner).isEmpty() && !profile.isEmpty()) {
            about.getChildAt(about.getChildCount()-1).setOnLongClickListener(v -> {
                openGitHub("", "");
                return true;
            });
        }

        TextView empty=AlpineUi.label(this,"No settings found. Try “font”, “keyboard” or “files”.",14,MUTED);
        empty.setPadding(dp(8),dp(30),dp(8),0);
        empty.setGravity(Gravity.CENTER);
        empty.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        empty.setVisibility(View.GONE);
        content.addView(empty,-1,-2);

        LinearLayout[] groups={aiCard,termCard,toolsCard,about};
        java.util.Map<View,String> index=new java.util.HashMap<>();
        for(LinearLayout group:groups){
            TextView heading=(TextView)content.getChildAt(content.indexOfChild(group)-1);
            heading.setAccessibilityHeading(true);
            for(int i=0;i<group.getChildCount();i++){
                View row=group.getChildAt(i);
                if(titles.containsKey(row))index.put(row,SettingsSearch.index(heading.getText().toString(),titles.get(row)));
            }
        }
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){
                if(s.length()==0)previousScroll=scroll.getScrollY();
            }
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(android.text.Editable text){
                boolean filtering=text.length()>0;
                clear.setVisibility(filtering?View.VISIBLE:View.GONE);
                SettingsSearch query=new SettingsSearch(text.toString());
                boolean any=false;
                for(LinearLayout group:groups){
                    View divider=null;
                    boolean visible=false;
                    for(int i=0;i<group.getChildCount();i++){
                        View row=group.getChildAt(i);
                        if(!index.containsKey(row)){
                            divider=row;
                            divider.setVisibility(View.GONE);
                            continue;
                        }
                        boolean match=query.matches(index.get(row));
                        row.setVisibility(match?View.VISIBLE:View.GONE);
                        if(match && visible && divider!=null)divider.setVisibility(View.VISIBLE);
                        visible|=match;
                    }
                    int visibility=visible?View.VISIBLE:View.GONE;
                    group.setVisibility(visibility);
                    content.getChildAt(content.indexOfChild(group)-1).setVisibility(visibility);
                    any|=visible;
                }
                empty.setVisibility(any?View.GONE:View.VISIBLE);
                scroll.post(()->scroll.scrollTo(0,search.length()==0?previousScroll:0));
            }
        });
        if(savedInstanceState!=null){
            search.setText(savedInstanceState.getString("query",""));
            previousScroll=savedInstanceState.getInt("previous");
            scroll.post(()->scroll.scrollTo(0,savedInstanceState.getInt("offset")));
        }
        vscreenFab = VScreenFab.attach(this);
    }

    private void hideKeyboard(){
        getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(search.getWindowToken(),0);
        search.clearFocus();
    }

    @Override public void onBackPressed(){
        if(search.length()>0){search.setText("");hideKeyboard();}
        else super.onBackPressed();
    }

    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        out.putString("query",search.getText().toString());
        out.putInt("previous",previousScroll);
        out.putInt("offset",scroll.getScrollY());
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
        label.setPadding(showDot?dp(6):0,0,dp(8),0);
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

        int enabled=0;
        for(GlobalRules rule:GlobalRules.read(getSharedPreferences(GlobalRules.STORE,0).getAll()))
            if(rule.enabled)enabled++;
        showDetail(contextRow,enabled==0?"Add instructions for all models":enabled+(enabled==1?" file enabled":" files enabled"));
        refreshServers();
    }

    private void refreshServers(){
        servers.read(this,(count,enabledRea)->{
            showServerStatus(count);
            reaEnabled=enabledRea;
            showReaStatus();
        });
    }

    private void showServerStatus(int activeCustom){
        AlpineMcpServer mcp = AlpineMcpServer.get(this);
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
        reaRow[1].removeCallbacks(reaTick);
        servers.cancel();
        if (vscreenFab != null) vscreenFab.onPause();
        super.onPause();
    }
}
