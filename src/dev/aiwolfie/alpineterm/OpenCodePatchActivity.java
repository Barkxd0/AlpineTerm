package dev.aiwolfie.alpineterm;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public final class OpenCodePatchActivity extends Activity {
    private static final int BG = AlpineUi.BG;
    private static final int CARD = AlpineUi.CARD;
    private static final int FIELD = AlpineUi.FIELD;
    private static final int BORDER = AlpineUi.BORDER;
    private static final int INK = AlpineUi.INK;
    private static final int MUTED = AlpineUi.MUTED;
    private static final int ACCENT = AlpineUi.PRIMARY;
    private static final int BLUE = AlpineUi.ICE;
    private static final int GREEN = AlpineUi.GREEN;
    private static final int AMBER = AlpineUi.AMBER;

    private final Handler main = new Handler(Looper.getMainLooper());
    private VScreenFab vscreenFab;
    private DeviceNetwork deviceNetwork;
    private boolean resumed;

    private LinearLayout networkOverview() {
        LinearLayout panel = card();
        TextView status = label("", 14, GREEN);
        PhoneUi.bold(status);
        cardHeader(panel, "↕", 0xff122c27, GREEN, "Device network", null);
        status.setPadding(0, dp(6), 0, dp(3));
        panel.addView(status, -1, -2);
        TextView details = label("", 13, MUTED);
        panel.addView(details, -1, -2);
        TextView note = label("Test GitHub checks github.com over Android’s connection. It doesn’t test the OpenCode route below.", 12, MUTED);
        note.setPadding(0, dp(8), 0, dp(10));
        panel.addView(note, -1, -2);
        TextView result = label("", 13, BLUE);
        result.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        result.setPadding(0, 0, 0, dp(10));
        panel.addView(result, -1, -2);
        TextView test = action("Test GitHub", FIELD, BORDER, ACCENT);
        TextView history = action("History", FIELD, BORDER, INK);
        LinearLayout row = new LinearLayout(this);
        row.setBaselineAligned(false);
        row.addView(test, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(new View(this), dp(8), 1);
        row.addView(history, new LinearLayout.LayoutParams(0, -2, 1));
        panel.addView(row, -1, -2);
        deviceNetwork = new DeviceNetwork(this, status, details, test, result, history);
        return panel;
    }
    private TextView headerBadge, installView, jbView, egressView, egressPill, mcpLinkBadge, vscreenView, outputView, modelButton;
    private EditText poolInput;
    private Switch autoJb, autoEgress, vscreenSwitch;
    private final TextView[] routeButtons = new TextView[EgressManager.Route.values().length];
    private TextView applyButton, syncPromptsButton, rotateButton, resetButton, saveButton, fetchPoolButton;
    private TextView openVScreenButton, vscreenSizeButton, vscreenIdleButton;
    private TextView jbModelsHeader;
    private LinearLayout jbModelsContainer;
    private boolean applying, egressBusy, infoRunning, bindingUi;
    private final VScreenManager.StateListener vscreenListener = s -> main.post(() -> {
        if (!isFinishing() && !isDestroyed()) refreshVScreenInfo();
    });

    static void open(Activity activity) {
        activity.startActivity(new android.content.Intent(activity, OpenCodePatchActivity.class));
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable shape(int color, int stroke, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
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

    private TextView action(String text, int fill, int stroke, int color) {
        if (fill == ACCENT && stroke == 0) {
            TextView primary = AlpineUi.primaryButton(this, text);
            if(PhoneUi.phone(this)) PhoneUi.bold(primary);
            primary.setMinHeight(dp(48));
            primary.setPadding(dp(10), dp(9), dp(10), dp(9));
            return primary;
        }
        TextView v = label(text, 14, color);
        v.setGravity(Gravity.CENTER);
        PhoneUi.bold(v);
        v.setClickable(true);
        v.setFocusable(true);
        v.setMinHeight(dp(48));
        v.setPadding(dp(8), dp(9), dp(8), dp(9));
        int usedFill = fill == 0xff1e293b ? 0xff1a3036 : fill;
        int usedStroke = stroke == BORDER ? AlpineUi.BORDER_FROST : stroke;
        RippleDrawable r = new RippleDrawable(
                ColorStateList.valueOf(0x3376e3cf),
                shape(usedFill, usedStroke, 12),
                shape(Color.WHITE, 0, 12));
        v.setBackground(r);
        return v;
    }

    private LinearLayout card() {
        LinearLayout panel = AlpineUi.card(this);
        int pad = dp(PhoneUi.phone(this) ? 14 : 18);
        panel.setPadding(pad, pad, pad, pad);
        return panel;
    }

    private LinearLayout cardHeader(LinearLayout parent, String glyph, int badgeBg, int badgeFg, String title, TextView rightPill) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, dp(4));

        TextView icon = new TextView(this);
        icon.setText(glyph);
        PhoneUi.size(icon,13);
        icon.setTextColor(badgeFg);
        PhoneUi.bold(icon);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(shape(badgeBg, 0, 9));
        row.addView(icon, dp(30), dp(30));

        TextView t = label(title, 15, INK);
        PhoneUi.bold(t);
        t.setPadding(dp(10), 0, dp(8), 0);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));

        if (rightPill != null) row.addView(rightPill, -2, -2);
        parent.addView(row, -1, -2);
        return row;
    }

    private void styleSwitch(Switch sw) {
        AlpineUi.styleSwitch(sw);
        PhoneUi.regular(sw);
        sw.setMinHeight(dp(52));
        sw.setSwitchPadding(dp(12));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        JailbreakManager jb = JailbreakManager.get(this);
        EgressManager egress = EgressManager.get(this);
        VScreenManager vscreen = VScreenManager.get(this);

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
        TextView title = label("OpenCode", 19, INK);
        PhoneUi.bold(title);
        title.setPadding(dp(6), 0, 0, 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, -1, 1));

        headerBadge = label("Checking…", 12, MUTED);
        headerBadge.setPadding(dp(10), dp(4), dp(10), dp(4));
        headerBadge.setBackground(shape(CARD, AlpineUi.BORDER_FROST, 20));


        root.addView(AlpineUi.hairline(this, 0));

        boolean phone = PhoneUi.phone(this);
        LinearLayout body = new LinearLayout(this);
        body.setBaselineAligned(false);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout tabs = new LinearLayout(this);
        tabs.setBackground(shape(AlpineUi.SURFACE, BORDER, 16));
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        body.addView(tabs);

        ScrollView scroll = new ScrollView(this);
        body.addView(scroll);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, -1, -2);

        // Hero status + Apply button
        LinearLayout heroCard = card();
        heroCard.setBackground(AlpineUi.heroGradient(this, 18));
        content.addView(heroCard, -1, -2);
        headerBadge.setGravity(Gravity.CENTER);
        LinearLayout status = new LinearLayout(this);
        status.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.drawable.opencode_logo);
        status.addView(logo, dp(20), dp(20));
        TextView heading = label("Installation", 15, INK);
        PhoneUi.bold(heading);
        heading.setPadding(dp(10), 0, dp(4), 0);
        status.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        headerBadge.setMaxWidth(dp(128));
        status.addView(headerBadge, -2, -2);
        heroCard.addView(status, -1, -2);
        installView = label("Checking installed OpenCode…", 13, MUTED);
        installView.setPadding(0, dp(8), 0, 0);
        installView.setLineSpacing(0, 1.2f);
        heroCard.addView(installView, -1, -2);

        applyButton = action("Apply patch & sync", ACCENT, 0, 0xffffffff);
        applyButton.setContentDescription("Apply patch and sync prompts");
        applyButton.setOnClickListener(v -> applyPatch());
        LinearLayout.LayoutParams applySize = new LinearLayout.LayoutParams(-1, -2);
        applySize.topMargin = dp(14);
        applySize.gravity = Gravity.END;
        heroCard.addView(applyButton, applySize);

        outputView = label("", 12, INK);
        outputView.setBackground(shape(FIELD, BORDER, 12));
        outputView.setPadding(dp(12), dp(10), dp(12), dp(10));
        outputView.setLineSpacing(0, 1.2f);
        outputView.setVisibility(View.GONE);
        LinearLayout.LayoutParams outSize = new LinearLayout.LayoutParams(-1, -2);
        outSize.topMargin = dp(10);
        content.addView(outputView, outSize);

        // Card 1: Auto Jailbreak
        LinearLayout jbCard = card();
        LinearLayout.LayoutParams jbLp = new LinearLayout.LayoutParams(-1, -2);
        jbLp.topMargin = dp(14);
        content.addView(jbCard, jbLp);
        cardHeader(jbCard, "JB", 0xff162940, BLUE, "Auto Jailbreak", null);

        autoJb = new Switch(this);
        styleSwitch(autoJb);
        autoJb.setText("Inject prompt via instructions");
        autoJb.setTextColor(INK);
        PhoneUi.size(autoJb, 15);
        autoJb.setChecked(jb.autoJb());
        jbCard.addView(autoJb, -1, -2);

        LinearLayout modelRow = new LinearLayout(this);
        modelRow.setOrientation(LinearLayout.HORIZONTAL);
        modelRow.setGravity(Gravity.CENTER_VERTICAL);
        modelButton = label("", 14, INK);
        modelButton.setBackground(shape(FIELD, BORDER, 11));
        modelButton.setMinHeight(dp(48));
        modelButton.setPadding(dp(10), dp(8), dp(10), dp(8));
        modelButton.setClickable(true);
        modelButton.setFocusable(true);
        modelButton.setOnClickListener(v -> pickModelDialog());
        modelRow.addView(modelButton, new LinearLayout.LayoutParams(0, -2, 1));

        syncPromptsButton = action("Sync", 0xff1e293b, BORDER, BLUE);
        LinearLayout.LayoutParams syncLp = new LinearLayout.LayoutParams(dp(74), -2);
        syncLp.leftMargin = dp(8);
        syncPromptsButton.setOnClickListener(v -> runSimple("Syncing jailbreak prompts…", () -> {
            JailbreakManager.get(this).syncAll(new JailbreakManager.Listener() {
                @Override public void onProgress(String message) {
                    main.post(() -> { if (!isFinishing() && !isDestroyed()) showOutput(message); });
                }
                @Override public void onDone(boolean ok, String message) {
                    main.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        showOutput(message);
                        refreshInfo();
                    });
                }
            });
        }));
        modelRow.addView(syncPromptsButton, syncLp);
        LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(-1, -2);
        mrLp.setMargins(0, dp(4), 0, dp(8));
        jbCard.addView(modelRow, mrLp);

        jbModelsHeader = label("Available model JB toggles", 12, BLUE);
        PhoneUi.bold(jbModelsHeader);
        jbModelsHeader.setPadding(dp(2), dp(6), dp(2), dp(4));
        jbCard.addView(jbModelsHeader, -1, -2);

        jbModelsContainer = new LinearLayout(this);
        jbModelsContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams jmcLp = new LinearLayout.LayoutParams(-1, -2);
        jmcLp.bottomMargin = dp(8);
        jbCard.addView(jbModelsContainer, jmcLp);

        jbView = label("", 12, MUTED);
        jbView.setLineSpacing(0, 1.2f);
        jbCard.addView(jbView, -1, -2);
        autoJb.setOnCheckedChangeListener((button, checked) -> {
            if (bindingUi) return;
            jb.setAutoJb(checked);
            autoJb.setEnabled(false);
            showOutput(checked ? "Enabling Auto JB & syncing OpenCode…" : "Disabling Auto JB & cleaning config…");
            jb.applyActiveAsync(new JailbreakManager.Listener() {
                @Override public void onProgress(String message) {}
                @Override public void onDone(boolean ok, String message) {
                    main.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        autoJb.setEnabled(true);
                        showOutput(message);
                        refreshInfo();
                    });
                }
            });
        });

        // Card 2: Egress & Reset Usage
        LinearLayout egressCard = card();
        LinearLayout.LayoutParams egLp = new LinearLayout.LayoutParams(-1, -2);

        LinearLayout networkPage = new LinearLayout(this);
        networkPage.setOrientation(LinearLayout.VERTICAL);
        content.addView(networkPage, -1, -2);
        networkPage.addView(networkOverview(), -1, -2);
        egLp.topMargin = dp(12);
        networkPage.addView(egressCard, egLp);
        egressPill = label("Direct", 12, GREEN);
        egressPill.setPadding(dp(8), dp(3), dp(8), dp(3));
        egressPill.setBackground(shape(FIELD, BORDER, 12));
        cardHeader(egressCard, "⇄", 0xff122c27, GREEN, "OpenCode route", egressPill);
        LinearLayout routesWrap = new LinearLayout(this);
        routesWrap.setOrientation(LinearLayout.VERTICAL);
        EgressManager.Route[] allRoutes = EgressManager.Route.values();
        for (int start = 0; start < allRoutes.length; start += 2) {
            LinearLayout routeRow = new LinearLayout(this);
            routeRow.setBaselineAligned(false);
            for (int j = start; j < Math.min(start + 2, allRoutes.length); j++) {
                final EgressManager.Route route = allRoutes[j];
                TextView option = action(route.label, FIELD, BORDER, INK);
                PhoneUi.size(option, PhoneUi.phone(this) ? 12 : 14);
                option.setPadding(dp(4), dp(7), dp(4), dp(7));
                option.setOnClickListener(v -> {
                    if (route == EgressManager.Route.POOL
                            && !poolInput.getText().toString().equals(egress.poolText())) {
                        showOutput("Save your proxy pool before connecting.");
                        return;
                    }
                    runConnection(route, route != EgressManager.Route.DIRECT);
                });
                routeButtons[route.ordinal()] = option;
                LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -1, 1);
                cell.setMargins(dp(2), 0, dp(2), 0);
                routeRow.addView(option, cell);
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            if (start > 0) rlp.topMargin = dp(6);
            routesWrap.addView(routeRow, rlp);
        }
        egressCard.addView(routesWrap, -1, -2);
        TextView hint=label("Tap a route to connect. Proxy pool verifies free-model access and clears stale limit holds before connecting.",12,MUTED);
        hint.setPadding(0,dp(8),0,dp(14));
        egressCard.addView(hint,-1,-2);

        TextView poolHint = label("Proxy pool — one per line (http://, https://, socks5://, or {session})", 12, MUTED);
        egressCard.addView(poolHint, -1, -2);
        poolInput = new EditText(this);
        poolInput.setText(egress.poolText());
        poolInput.setHint("http://user:pass@host:port\nhttp://user-session-{session}:pass@host:port\nsocks5://host:port");
        poolInput.setHintTextColor(0xff475569);
        poolInput.setTextColor(INK);
        PhoneUi.size(poolInput,13);
        poolInput.setTypeface(Typeface.MONOSPACE);
        poolInput.setGravity(Gravity.TOP | Gravity.START);
        poolInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        poolInput.setBackground(shape(FIELD, BORDER, 11));
        poolInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        if(phone) {
            poolInput.setTypeface(Typeface.MONOSPACE);
            PhoneUi.size(poolInput,12);
            poolInput.setHintTextColor(0xff8396ab);
        }
        poolInput.setMinLines(3);
        poolInput.setMaxLines(6);
        LinearLayout.LayoutParams poolSize = new LinearLayout.LayoutParams(-1, -2);
        poolSize.setMargins(0, dp(4), 0, dp(8));
        egressCard.addView(poolInput, poolSize);

        LinearLayout poolActions = new LinearLayout(this);
        poolActions.setBaselineAligned(false);
        saveButton = action("Save proxy pool", 0xff1e293b, BORDER, INK);
        saveButton.setOnClickListener(v -> savePool());
        fetchPoolButton = action("Fetch free exits", 0xff122c27, BORDER, GREEN);
        fetchPoolButton.setOnClickListener(v -> fetchFreePool());
        LinearLayout.LayoutParams pHalf1 = new LinearLayout.LayoutParams(0, -1, 1);
        pHalf1.setMargins(0, 0, dp(4), 0);
        LinearLayout.LayoutParams pHalf2 = new LinearLayout.LayoutParams(0, -1, 1);
        pHalf2.setMargins(dp(4), 0, 0, 0);
        poolActions.addView(saveButton, pHalf1);
        poolActions.addView(fetchPoolButton, pHalf2);
        egressCard.addView(poolActions, -1, -2);

        autoEgress = new Switch(this);
        styleSwitch(autoEgress);
        autoEgress.setText("Auto rotate on free-limit log");
        autoEgress.setTextColor(INK);
        PhoneUi.size(autoEgress,15);
        autoEgress.setChecked(egress.autoEgress());
        autoEgress.setOnCheckedChangeListener((button, checked) -> {
            if (bindingUi) return;
            egress.setAutoEgress(checked);
            refreshInfo();
        });
        egressCard.addView(autoEgress, -1, -2);

        LinearLayout egressButtons = new LinearLayout(this);
        egressButtons.setOrientation(LinearLayout.HORIZONTAL);
        rotateButton = action("Rotate exit", 0xff1e293b, BORDER, BLUE);
        resetButton = action("Reset usage", ACCENT, 0, 0xffffffff);
        rotateButton.setOnClickListener(v -> runRotate(false));
        resetButton.setOnClickListener(v -> runRotate(true));
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, -2, 1);
        half.setMargins(0, 0, dp(4), 0);
        egressButtons.addView(rotateButton, half);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, -2, 1);
        half2.setMargins(dp(4), 0, 0, 0);
        egressButtons.addView(resetButton, half2);
        egressCard.addView(egressButtons, -1, -2);

        egressView = label("", 12, MUTED);
        egressView.setPadding(0, dp(10), 0, 0);
        egressView.setLineSpacing(0, 1.2f);
        egressCard.addView(egressView, -1, -2);

        // Card 3: MCP Servers link (separate dedicated page)
        LinearLayout mcpLinkCard = card();
        LinearLayout.LayoutParams mlLp = new LinearLayout.LayoutParams(-1, -2);

        content.addView(mcpLinkCard, mlLp);
        LinearLayout mcpLinkRow = new LinearLayout(this);
        mcpLinkRow.setOrientation(LinearLayout.HORIZONTAL);
        mcpLinkRow.setGravity(Gravity.CENTER_VERTICAL);
        mcpLinkRow.setBackground(new RippleDrawable(
                ColorStateList.valueOf(0x285e81f4), null, shape(Color.WHITE, 0, 12)));
        mcpLinkRow.setClickable(true);
        mcpLinkRow.setFocusable(true);
        mcpLinkRow.setPadding(dp(2), dp(2), dp(2), dp(2));
        mcpLinkRow.setOnClickListener(v -> McpServersActivity.open(this));

        android.widget.ImageView mcpIcon=new android.widget.ImageView(this);
        mcpIcon.setImageResource(R.drawable.pref_nodes);
        mcpIcon.setColorFilter(BLUE);
        mcpIcon.setPadding(dp(5),dp(5),dp(5),dp(5));
        mcpLinkRow.setMinimumHeight(dp(48));
        mcpIcon.setBackground(shape(0xff18353a, 0, 9));
        mcpLinkRow.addView(mcpIcon, dp(30), dp(30));

        LinearLayout mcpTitles = new LinearLayout(this);
        mcpTitles.setOrientation(LinearLayout.VERTICAL);
        mcpTitles.setPadding(dp(10), 0, dp(8), 0);
        TextView mcpT = label("MCP servers", 15, INK);
        PhoneUi.bold(mcpT);
        mcpTitles.addView(mcpT);
        mcpTitles.addView(label("Manage servers and browse the catalog", 12, MUTED));
        mcpLinkRow.addView(mcpTitles, new LinearLayout.LayoutParams(0, -2, 1));

        mcpLinkBadge = label("", 12, GREEN);
        mcpLinkBadge.setPadding(dp(6), 0, dp(6), 0);
        mcpLinkRow.addView(mcpLinkBadge, -2, -2);

        android.widget.ImageView chev = new android.widget.ImageView(this);
        chev.setImageResource(R.drawable.ui_chevron);
        chev.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        mcpLinkRow.addView(chev, dp(18), dp(18));
        mcpLinkCard.addView(mcpLinkRow, -1, -2);

        // Card 4: Virtual Screen
        LinearLayout vCard = card();
        LinearLayout.LayoutParams vsLp = new LinearLayout.LayoutParams(-1, -2);
        vsLp.topMargin = dp(14);
        content.addView(vCard, vsLp);
        cardHeader(vCard, "▶", 0xff122c27, GREEN, "Virtual screen", null);

        vscreenSwitch = new Switch(this);
        styleSwitch(vscreenSwitch);
        vscreenSwitch.setText("Enable hidden display for AI");
        vscreenSwitch.setTextColor(INK);
        PhoneUi.size(vscreenSwitch,15);
        vscreenSwitch.setChecked(vscreen.isEnabled());
        vscreenSwitch.setEnabled(VScreenManager.isSupported());
        vscreenSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (bindingUi) return;
            vscreen.setEnabled(checked);
            refreshVScreenInfo();
        });
        vscreenSwitch.setMinHeight(dp(48));
        vCard.addView(vscreenSwitch, -1, -2);

        LinearLayout vOpts = new LinearLayout(this);
        vscreenSizeButton = action("", FIELD, BORDER, INK);
        vscreenSizeButton.setOnClickListener(v -> cycleVScreenSize());
        vscreenIdleButton = action("", FIELD, BORDER, INK);
        vscreenIdleButton.setOnClickListener(v -> cycleVScreenIdle());
        vOpts.setBaselineAligned(false);
        vOpts.addView(vscreenSizeButton);
        vOpts.addView(vscreenIdleButton);
        vOpts.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(r<=l || r-l==or-ol)return;
            boolean paired=r-l>=dp(320*getResources().getConfiguration().fontScale);
            vOpts.setOrientation(paired?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(paired?0:-1,paired?-1:-2,paired?1.35f:0);
            size.setMarginEnd(paired?dp(8):0);
            size.bottomMargin=paired?0:dp(6);
            vscreenSizeButton.setLayoutParams(size);
            vscreenIdleButton.setLayoutParams(new LinearLayout.LayoutParams(paired?0:-1,paired?-1:-2,paired?1:0));
            PhoneUi.size(vscreenSizeButton,paired?12:14);
            PhoneUi.size(vscreenIdleButton,paired?12:14);
        });
        LinearLayout.LayoutParams vOptsLp = new LinearLayout.LayoutParams(-1, -2);
        vOptsLp.setMargins(0, dp(4), 0, dp(8));
        vCard.addView(vOpts, vOptsLp);

        openVScreenButton = action("Open virtual screen", 0xff1e293b, BORDER, GREEN);
        openVScreenButton.setOnClickListener(v -> VScreenOverlay.show(this, () -> {
            refreshVScreenInfo();
            if (vscreenFab != null) vscreenFab.refresh();
        }));
        vCard.addView(openVScreenButton, -1, -2);

        vscreenView = label("", 12, MUTED);
        vscreenView.setPadding(0, dp(8), 0, 0);
        vscreenView.setLineSpacing(0, 1.2f);
        vCard.addView(vscreenView, -1, -2);

        String versionLabel = "Alpine Terminal " + Recovery.installedVersion(this);
        TextView footer = label(versionLabel + "  ·  ARM64  ·  PRoot", 12, 0xff64748b);
        if(phone) {
            footer.setText(versionLabel);
            PhoneUi.size(footer,11);
            footer.setTextColor(MUTED);
        }
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(18), 0, 0);
        content.addView(footer, -1, -2);

        if (state != null) {
            section = state.getInt("settingsSection");
            for(int i=0;i<offsets.length;i++)offsets[i]=state.getInt("offset"+i);
        }
        installSections(root, tabs, scroll, heroCard, jbCard, networkPage, mcpLinkCard, vCard);
        vscreenFab = VScreenFab.attach(this);
    }

    private int section;
    private final int[] offsets=new int[3];
    private ScrollView pageScroll;
    private final ServerStatus servers=new ServerStatus();

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("settingsSection", section);
        offsets[section]=pageScroll.getScrollY();
        for(int i=0;i<offsets.length;i++)state.putInt("offset"+i,offsets[i]);
    }


    private void installSections(LinearLayout root, LinearLayout tabs, ScrollView scroll,
                                 View hero, View prompts, View network, View mcp, View display) {
        pageScroll=scroll;
        String[] names = {"Setup", "Network", "Tools"};
        Runnable update = () -> {
            hero.setVisibility(section == 0 ? View.VISIBLE : View.GONE);
            prompts.setVisibility(hero.getVisibility());
            deviceNetwork.watch(resumed && section == 1);
            network.setVisibility(section == 1 ? View.VISIBLE : View.GONE);
            mcp.setVisibility(section == 2 ? View.VISIBLE : View.GONE);
            display.setVisibility(mcp.getVisibility());
            for (int i = 0; i < tabs.getChildCount(); i++) {
                TextView tab = (TextView) tabs.getChildAt(i);
                boolean selected = i == section;
                tab.setSelected(selected);
                tab.setTextColor(selected ? AlpineUi.ICE : MUTED);
                tab.setBackground(AlpineUi.ripple(this, shape(selected ? 0xff1a3c40 : 0,
                        selected ? AlpineUi.BORDER_FROST : 0, 12), 12));
            }
        };
        for (int i = 0; i < names.length; i++) {
            int index = i;
            TextView tab = label(names[i], 14, MUTED);
            tab.setGravity(Gravity.CENTER);
            tab.setMinHeight(dp(48));
            if(PhoneUi.phone(this)) PhoneUi.size(tab,13);
            PhoneUi.bold(tab);
            tab.setFocusable(true);
            tab.setOnClickListener(v -> {
                if (section == index) return;
                root.requestFocus();
                getSystemService(android.view.inputmethod.InputMethodManager.class)
                        .hideSoftInputFromWindow(root.getWindowToken(), 0);
                offsets[section]=scroll.getScrollY();
                section = index;
                outputView.setVisibility(View.GONE);
                update.run();
                scroll.post(()->scroll.scrollTo(0,offsets[section]));
            });
            tabs.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
        }
        update.run();
        scroll.post(()->scroll.scrollTo(0,offsets[section]));
        LinearLayout body = (LinearLayout) tabs.getParent();
        arrangeSections(body, tabs, scroll, getResources().getDisplayMetrics().widthPixels);
        body.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (r-l != or-ol && r > l) arrangeSections(body, tabs, scroll, r-l);
        });
    }

    // Keep the editor and its selection alive across rotation and split-screen resizing.
    private void arrangeSections(LinearLayout body, LinearLayout tabs, ScrollView scroll, int width) {
        boolean wide = width >= dp(600);
        int rail = wide ? dp(width >= dp(800) ? 200 : 160) : 0;
        int gutter = dp(wide ? 20 : 12);
        int inset = Math.max(gutter, (width - rail - (wide ? gutter : 0) - dp(640)) / 2);
        body.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        tabs.setOrientation(wide ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams nav = new LinearLayout.LayoutParams(wide ? rail : -1, -2);
        nav.setMargins(gutter, gutter, wide ? 0 : gutter, 0);
        tabs.setLayoutParams(nav);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(wide ? 0 : -1, wide ? -1 : 0, 1));
        scroll.getChildAt(0).setPadding(inset, gutter, inset, dp(32));
        LinearLayout.LayoutParams apply = (LinearLayout.LayoutParams) applyButton.getLayoutParams();
        apply.width = wide ? -2 : -1;
        applyButton.setMinWidth(wide ? dp(200) : 0);
        applyButton.setLayoutParams(apply);
        int[] icons = {R.drawable.chat_settings, R.drawable.chat_web, R.drawable.chat_folder};
        for (int i = 0; i < tabs.getChildCount(); i++) {
            TextView tab = (TextView) tabs.getChildAt(i);
            tab.setLayoutParams(new LinearLayout.LayoutParams(wide ? -1 : 0, -2, wide ? 0 : 1));
            tab.setGravity(wide ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.CENTER);
            int pad = wide ? dp(12) : 0;
            tab.setPadding(pad, dp(6), pad, dp(6));
            tab.setCompoundDrawablesRelativeWithIntrinsicBounds(wide ? icons[i] : 0, 0, 0, 0);
            tab.setCompoundDrawablePadding(dp(10));
            tab.setCompoundDrawableTintList(new ColorStateList(
                    new int[][] {{android.R.attr.state_selected}, {}}, new int[] {BLUE, MUTED}));
        }
    }

    private void pickModelDialog() {
        JailbreakManager jb = JailbreakManager.get(this);
        java.util.List<JailbreakManager.AvailableModel> avail = jb.availableModels();
        String[] models = new String[avail.size()];
        String[] labels = new String[avail.size()+1];
        labels[0] = "Follow chat model";
        int checked = jb.manualModel() ? -1 : 0;
        String cur = JailbreakManager.canonicalModelKey(jb.selectedModel());
        for (int i = 0; i < avail.size(); i++) {
            JailbreakManager.AvailableModel am = avail.get(i);
            models[i] = am.modelId;
            if (jb.manualModel() && JailbreakManager.canonicalModelKey(am.modelId).equals(cur)) checked = i+1;
            labels[i+1] = am.promptTitle + " (" + am.modelId + ")" + (am.enabled ? "" : " [OFF]");
        }
        new AlertDialog.Builder(this)
                .setTitle("Select available model")
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    if (!jb.chooseModel(which == 0 ? null : models[which-1])) {
                        showOutput("Could not save the model selection.");
                        return;
                    }
                    d.dismiss();
                    showOutput("Updating Auto JB prompt…");
                    jb.applyActiveAsync(new JailbreakManager.Listener() {
                        @Override public void onProgress(String message) {}
                        @Override public void onDone(boolean ok, String msg) {
                            main.post(() -> {
                                if (isFinishing() || isDestroyed()) return;
                                showOutput(msg);
                                refreshInfo();
                            });
                        }
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void applyPatch() {
        if (applying) return;
        applying = true;
        setButtonsEnabled();
        showOutput("Applying patch…");
        OpenCodePatch.apply(this, new OpenCodePatch.Listener() {
            @Override public void onProgress(String message) {
                main.post(() -> { if (!isFinishing() && !isDestroyed()) showOutput(message); });
            }
            @Override public void onDone(boolean ok, String message) {
                main.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    applying = false;
                    setButtonsEnabled();
                    showOutput(message);
                    refreshInfo();
                    Toast.makeText(OpenCodePatchActivity.this, ok ? "OpenCode patched" : "Patch failed",
                            Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void savePool() {
        EgressManager egress = EgressManager.get(this);
        String message = egress.savePool(poolInput.getText().toString());
        showOutput(message);
        refreshInfo();
    }

    private void fetchFreePool() {
        if (egressBusy) return;
        egressBusy = true;
        setButtonsEnabled();
        showOutput("Harvesting & probing live free exits (monosans / proxifly)…");
        EgressManager.get(this).fetchFreeExits(this, new EgressManager.Listener() {
            @Override public void onProgress(String message) {
                main.post(() -> { if (!isFinishing() && !isDestroyed()) showOutput(message); });
            }
            @Override public void onDone(boolean ok, String message) {
                main.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    egressBusy = false;
                    setButtonsEnabled();
                    if (ok) poolInput.setText(EgressManager.get(OpenCodePatchActivity.this).poolText());
                    showOutput(message);
                    refreshInfo();
                    Toast.makeText(OpenCodePatchActivity.this, ok ? "Free exits added" : "Harvest failed",
                            Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void runRotate(boolean reset) {
        runConnection(EgressManager.get(this).route(),reset);
    }

    private void runConnection(EgressManager.Route route, boolean reset) {
        if (egressBusy) return;
        egressBusy = true;
        setButtonsEnabled();
        showOutput(reset ? "Resetting free usage & clearing session holds…" : "Connecting to " + route.label + "…");
        EgressManager.get(this).connect(this, route, reset, new EgressManager.Listener() {
            @Override public void onProgress(String message) {
                main.post(() -> { if (!isFinishing() && !isDestroyed()) showOutput(message); });
            }
            @Override public void onDone(boolean ok, String message) {
                main.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    egressBusy = false;
                    setButtonsEnabled();
                    showOutput(message);
                    refreshInfo();
                    Toast.makeText(OpenCodePatchActivity.this, ok ? "Network updated" : "Connection check failed",
                            Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void setButtonsEnabled() {
        boolean enabled = !applying && !egressBusy;
        applyButton.setEnabled(enabled);
        applyButton.setAlpha(enabled ? 1f : 0.5f);
        for (TextView button : routeButtons) button.setEnabled(!egressBusy);
        saveButton.setEnabled(!egressBusy);
        fetchPoolButton.setEnabled(!egressBusy);
        fetchPoolButton.setAlpha(egressBusy ? 0.5f : 1f);
        rotateButton.setEnabled(!egressBusy);
        rotateButton.setAlpha(egressBusy ? 0.5f : 1f);
        resetButton.setEnabled(!egressBusy);
        resetButton.setAlpha(egressBusy ? 0.5f : 1f);
    }

    private void runSimple(String message, Runnable work) {
        showOutput(message);
        new Thread(work, "alpine-patch-ui").start();
    }

    private void showOutput(String message) {
        if (message == null || message.isEmpty()) return;
        outputView.setVisibility(View.VISIBLE);
        outputView.setText(message);
    }

    private void refreshInfo() {
        JailbreakManager jb = JailbreakManager.get(this);
        EgressManager egress = EgressManager.get(this);
        String binary = OpenCodePatch.guestBinary(this);
        boolean applied = OpenCodePatch.isApplied(this);
        if (binary == null) {
            installView.setText("OpenCode not detected.\nRun install-opencode in a shell first, then tap Apply patch.");
            headerBadge.setText("● Not installed");
            headerBadge.setTextColor(AMBER);
        } else {
            installView.setText("Binary: " + binary + "\nConfig: /root/.config/opencode/opencode.json");
            headerBadge.setText(applied ? "● Ready" : "● Unpatched");
            headerBadge.setTextColor(applied ? GREEN : AMBER);
        }
        if (binary != null && !infoRunning) {
            infoRunning = true;
            final String path = binary;

            new Thread(() -> {
                String version = OpenCodePatch.version(getApplicationContext());
                main.post(() -> {
                    infoRunning = false;
                    if (isFinishing() || isDestroyed()) return;
                    if (version != null && !version.isEmpty() && path.equals(OpenCodePatch.guestBinary(OpenCodePatchActivity.this))) {
                        installView.setText("Version: " + version + "\nBinary: " + path);

                    }
                });
            }, "alpine-patch-info").start();
        }
        bindingUi = true;
        try {
            autoJb.setChecked(jb.autoJb());
            autoEgress.setChecked(egress.autoEgress());
            EgressManager.Route current=egress.route();
            for(EgressManager.Route route:EgressManager.Route.values()) {
                boolean selected=current==route;
                TextView option=routeButtons[route.ordinal()];
                option.setSelected(selected);
                option.setTextColor(selected?GREEN:INK);
                option.setBackground(AlpineUi.ripple(this,shape(selected?0xff123a36:FIELD,selected?GREEN:BORDER,12),12));
            }
            int visibility=current==EgressManager.Route.DIRECT?View.GONE:View.VISIBLE;
            autoEgress.setVisibility(visibility);
            ((View)rotateButton.getParent()).setVisibility(visibility);
            vscreenSwitch.setChecked(VScreenManager.get(this).isEnabled());
        } finally {
            bindingUi = false;
        }
        String[] mapped = jb.mappedPrompt(jb.selectedModel());
        modelButton.setText((jb.manualModel() ? "Pinned · " : "Auto · ") + mapped[1] + "  ▾");
        renderAvailableJbModels(jb, applied);
        jbView.setText(jb.statusText());
        String badge=egress.routeBadge();
        egressPill.setText(badge);
        egressPill.setTextColor("Offline".equals(badge)?AMBER:GREEN);
        egressView.setText(egress.activeStatus() + "\n" + egress.lastStatus());
        servers.refresh(this,activeCustom->{
            AlpineMcpServer mcp=AlpineMcpServer.get(this);
            int total=(mcp.enabled()?1:0)+(mcp.analyzerEnabled()?1:0)+activeCustom;
            mcpLinkBadge.setText(total==0?"Off":total+" enabled");
            mcpLinkBadge.setTextColor(total==0?MUTED:GREEN);
        });
        refreshVScreenInfo();
    }

    private void renderAvailableJbModels(JailbreakManager jb, boolean applied) {
        if (jbModelsContainer == null || jbModelsHeader == null) return;
        jbModelsContainer.removeAllViews();
        if (!applied) {
            jbModelsHeader.setText("Available model JB toggles · patch OpenCode first");
            jbModelsHeader.setTextColor(MUTED);
            jbModelsContainer.setVisibility(View.GONE);
            return;
        }
        jbModelsContainer.setVisibility(View.VISIBLE);
        java.util.List<JailbreakManager.AvailableModel> items = jb.availableModels();
        int onCount = 0;
        for (JailbreakManager.AvailableModel am : items) {
            if (am.enabled) onCount++;
        }
        jbModelsHeader.setText("Available model JB toggles · " + onCount + "/" + items.size() + " ON");
        jbModelsHeader.setTextColor(jb.autoJb() ? BLUE : MUTED);
        boolean masterOn = jb.autoJb();

        for (int i = 0; i < items.size(); i++) {
            JailbreakManager.AvailableModel am = items.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(shape(FIELD, BORDER, 10));
            row.setPadding(dp(10), dp(7), dp(8), dp(7));

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView title = label(am.displayName, 13, masterOn ? INK : MUTED);
            PhoneUi.bold(title);
            title.setSingleLine();
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(title);

            String sub = (am.cached ? "✓ " : "Pending sync · ")
                    + am.promptTitle
                    + (am.specificPrompt ? "" : " (generic)");
            int subColor = !masterOn ? MUTED : (am.cached ? (am.specificPrompt ? GREEN : BLUE) : AMBER);
            TextView subtitle = label(sub, 11, subColor);
            subtitle.setSingleLine();
            subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(subtitle);
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));

            Switch sw = new Switch(this);
            styleSwitch(sw);
            sw.setChecked(am.enabled);
            sw.setEnabled(masterOn);
            sw.setOnCheckedChangeListener((btn, checked) -> {
                if (bindingUi) return;
                jb.setModelJbEnabled(am.modelId, checked);
                boolean isCurrent = JailbreakManager.canonicalModelKey(am.modelId)
                        .equals(JailbreakManager.canonicalModelKey(jb.selectedModel()));
                if (isCurrent) {
                    showOutput((checked ? "Enabling JB for " : "Disabling JB for ") + am.modelId + "…");
                    jb.applyActiveAsync(new JailbreakManager.Listener() {
                        @Override public void onProgress(String message) {}
                        @Override public void onDone(boolean ok, String msg) {
                            main.post(() -> {
                                if (isFinishing() || isDestroyed()) return;
                                showOutput(msg);
                                refreshInfo();
                            });
                        }
                    });
                } else {
                    refreshInfo();
                }
            });
            row.addView(sw, -2, -2);

            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) rlp.topMargin = dp(6);
            jbModelsContainer.addView(row, rlp);
        }
    }

    private void cycleVScreenSize() {
        VScreenManager v = VScreenManager.get(this);
        VScreenManager.Size[] all = VScreenManager.Size.values();
        v.setSize(all[(v.size().ordinal() + 1) % all.length]);
        refreshVScreenInfo();
    }

    private void cycleVScreenIdle() {
        VScreenManager v = VScreenManager.get(this);
        int[] opts = {5, 10, 30, 0};
        int cur = v.idleMinutes();
        int next = opts[0];
        for (int i = 0; i < opts.length; i++) {
            if (opts[i] == cur) { next = opts[(i + 1) % opts.length]; break; }
        }
        v.setIdleMinutes(next);
        refreshVScreenInfo();
    }

    private void refreshVScreenInfo() {
        VScreenManager v = VScreenManager.get(this);
        VScreenManager.Size sz = v.size();
        int[] px = v.pixelsFor(sz);
        boolean paired=((LinearLayout)vscreenSizeButton.getParent()).getOrientation()==LinearLayout.HORIZONTAL;
        vscreenSizeButton.setText(sz.label + (paired?"\n":" · ") + px[0] + "×" + px[1]);
        int idle = v.idleMinutes();
        vscreenIdleButton.setText((paired?"Idle timeout\n":"Idle: ") + (idle == 0 ? "Never" : idle + " min"));
        VScreenManager.State s = v.state();
        if (!VScreenManager.isSupported()) {
            vscreenView.setText("Requires Android 11+ (API 30+).");
        } else if (s.running()) {
            vscreenView.setText("Running on display " + s.displayId + ": "
                    + s.logicalWidth() + "×" + s.logicalHeight());
        } else if (s.message != null && !s.message.isEmpty()) {
            vscreenView.setText("Off · " + s.message);
        } else {
            vscreenView.setText(v.isEnabled() ? "Off until used (needs root su or Shizuku)" : "Off");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        deviceNetwork.watch(section == 1);
        VScreenManager.get(this).addStateListener(vscreenListener);
        refreshInfo();
        if (vscreenFab != null) vscreenFab.onResume();
        new Thread(() -> {
            OpenCodePatch.startBackground(getApplicationContext());
            main.post(() -> { if (!isFinishing() && !isDestroyed()) refreshInfo(); });
        }, "alpine-patch-boot").start();
    }

    @Override
    protected void onPause() {
        resumed = false;
        deviceNetwork.watch(false);
        if (vscreenFab != null) vscreenFab.onPause();
        servers.cancel();
        VScreenManager.get(this).removeStateListener(vscreenListener);
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        finish();
    }
}
