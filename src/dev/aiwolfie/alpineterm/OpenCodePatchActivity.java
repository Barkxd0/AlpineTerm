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

/**
 * Redesigned OpenCode settings screen matching AntiGem's grouped-card palette:
 * Auto Jailbreak (model picker), Egress & Reset usage, and Virtual screen controls.
 */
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
    private TextView headerBadge, installView, jbView, egressView, egressPill, mcpLinkBadge, vscreenView, outputView, modelButton;
    private EditText poolInput;
    private Switch autoJb, autoEgress, warpSwitch, vscreenSwitch;
    private TextView applyButton, syncPromptsButton, rotateButton, resetButton, saveButton;
    private TextView openVScreenButton, vscreenSizeButton, vscreenIdleButton;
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
        int usedFill = fill == 0xff1e293b ? 0xff142235 : fill;
        int usedStroke = stroke == BORDER ? AlpineUi.BORDER_FROST : stroke;
        RippleDrawable r = new RippleDrawable(
                ColorStateList.valueOf(0x3365caff),
                shape(usedFill, usedStroke, 12),
                shape(Color.WHITE, 0, 12));
        v.setBackground(r);
        return v;
    }

    private LinearLayout card() {
        return AlpineUi.card(this);
    }

    private LinearLayout cardHeader(LinearLayout parent, String glyph, int badgeBg, int badgeFg, String title, TextView rightPill) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, dp(8));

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
        TextView back = label("", 14, BLUE);
        Controls.back(back);
        back.setOnClickListener(v -> onBackPressed());
        bar.addView(back, dp(48), -1);
        TextView title = label("OpenCode", 19, INK);
        PhoneUi.bold(title);
        title.setPadding(dp(6), 0, 0, 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, -1, 1));

        headerBadge = label("Checking…", 12, MUTED);
        headerBadge.setPadding(dp(10), dp(4), dp(10), dp(4));
        headerBadge.setBackground(shape(CARD, AlpineUi.BORDER_FROST, 20));


        root.addView(AlpineUi.hairline(this, 0));

        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(dp(10), dp(8), dp(10), dp(4));
        tabs.setBackgroundColor(AlpineUi.SURFACE);
        boolean phone=PhoneUi.phone(this);
        if(phone) {
            tabs.setPadding(dp(4),dp(4),dp(4),dp(4));
            tabs.setBackground(shape(CARD,BORDER,16));
        }
        LinearLayout.LayoutParams tabBounds=new LinearLayout.LayoutParams(-1,-2);
        if(phone) tabBounds.setMargins(dp(14),dp(12),dp(14),0);
        root.addView(tabs,tabBounds);
        ScrollView scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(12), dp(14), dp(32));
        scroll.addView(content);

        // Hero status + Apply button
        LinearLayout heroCard = card();
        heroCard.setBackground(AlpineUi.heroGradient(this, 18));
        content.addView(heroCard, -1, -2);
        headerBadge.setGravity(Gravity.CENTER);
        heroCard.addView(headerBadge, -2, -2);
        installView = label("Checking installed OpenCode…", 13, MUTED);
        installView.setPadding(0, dp(8), 0, 0);
        installView.setLineSpacing(0, 1.2f);
        heroCard.addView(installView, -1, -2);

        applyButton = action("Apply patch & sync", ACCENT, 0, 0xffffffff);
        applyButton.setContentDescription("Apply patch and sync prompts");
        applyButton.setOnClickListener(v -> applyPatch());
        LinearLayout.LayoutParams applySize = new LinearLayout.LayoutParams(-1, -2);
        applySize.topMargin = dp(12);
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
        autoJb.setTextSize(15);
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
        egLp.topMargin = phone?0:dp(14);
        content.addView(egressCard, egLp);
        egressPill = label("Direct", 12, GREEN);
        egressPill.setPadding(dp(8), dp(3), dp(8), dp(3));
        egressPill.setBackground(shape(FIELD, BORDER, 12));
        cardHeader(egressCard, "⇄", 0xff122c27, GREEN, "Egress & Reset usage", egressPill);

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

        saveButton = action("Save proxy pool", 0xff1e293b, BORDER, INK);
        saveButton.setOnClickListener(v -> savePool());
        egressCard.addView(saveButton, -1, -2);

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

        warpSwitch = new Switch(this);
        styleSwitch(warpSwitch);
        warpSwitch.setText("Built-in Cloudflare WARP rotation");
        warpSwitch.setTextColor(INK);
        PhoneUi.size(warpSwitch,15);
        warpSwitch.setChecked(egress.warpEnabled());
        warpSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (bindingUi) return;
            egress.setWarpEnabled(checked);
            refreshInfo();
        });
        egressCard.addView(warpSwitch, -1, -2);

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
        mlLp.topMargin = phone?0:dp(14);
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

        TextView mcpIcon = new TextView(this);
        mcpIcon.setText("⚡");
        PhoneUi.size(mcpIcon,13);
        mcpIcon.setTextColor(BLUE);
        PhoneUi.bold(mcpIcon);
        mcpIcon.setGravity(Gravity.CENTER);
        mcpIcon.setBackground(shape(0xff14283f, 0, 9));
        mcpLinkRow.addView(mcpIcon, dp(30), dp(30));

        LinearLayout mcpTitles = new LinearLayout(this);
        mcpTitles.setOrientation(LinearLayout.VERTICAL);
        mcpTitles.setPadding(dp(10), 0, dp(8), 0);
        TextView mcpT = label("MCP servers", 15, INK);
        PhoneUi.bold(mcpT);
        mcpTitles.addView(mcpT);
        mcpTitles.addView(label(phone?"Servers and catalog":"Manage alpine-bridge, popular catalog & repos",12,MUTED));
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
        vscreenSwitch.setText(phone?"Enable hidden display":"Use a virtual screen (hidden AI display)");
        vscreenSwitch.setTextColor(INK);
        PhoneUi.size(vscreenSwitch,15);
        vscreenSwitch.setChecked(vscreen.isEnabled());
        vscreenSwitch.setEnabled(VScreenManager.isSupported());
        vscreenSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (bindingUi) return;
            vscreen.setEnabled(checked);
            refreshVScreenInfo();
        });
        vCard.addView(vscreenSwitch, -1, -2);

        LinearLayout vOpts = new LinearLayout(this);
        boolean paired=phone && getResources().getConfiguration().screenWidthDp>=350
                && getResources().getConfiguration().fontScale<=1.15f;
        vOpts.setOrientation(paired?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        vscreenSizeButton = action("", FIELD, BORDER, INK);
        vscreenSizeButton.setOnClickListener(v -> cycleVScreenSize());
        vscreenIdleButton = action("", FIELD, BORDER, INK);
        vscreenIdleButton.setOnClickListener(v -> cycleVScreenIdle());
        LinearLayout.LayoutParams vHalf1 = new LinearLayout.LayoutParams(-1, -2);
        if(paired) {
            vHalf1.width=0;
            vHalf1.weight=1.35f;
            vHalf1.rightMargin=dp(8);
            PhoneUi.size(vscreenSizeButton,12);
            PhoneUi.size(vscreenIdleButton,12);
            vOpts.setBaselineAligned(false);
            vOpts.setMeasureWithLargestChildEnabled(true);
        } else vHalf1.bottomMargin = dp(6);
        vOpts.addView(vscreenSizeButton, vHalf1);
        LinearLayout.LayoutParams vHalf2 = new LinearLayout.LayoutParams(-1, -2);

        if(paired) {
            vHalf2.width=0;
            vHalf2.weight=1;
            vHalf1.height=vHalf2.height=-1;
        }
        vOpts.addView(vscreenIdleButton, vHalf2);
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

        TextView footer = label("Alpine Terminal 1.0.0-beta  ·  ARM64  ·  PRoot", 12, 0xff64748b);
        if(phone) {
            footer.setText("Alpine Terminal  ·  1.0.0-beta");
            PhoneUi.size(footer,11);
            footer.setTextColor(MUTED);
        }
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(18), 0, 0);
        content.addView(footer, -1, -2);

        installSections(root, tabs, scroll, heroCard, jbCard, egressCard, mcpLinkCard, vCard);
        vscreenFab = VScreenFab.attach(this);
    }

    private int section;
    private boolean compact;

    private void installSections(LinearLayout root, LinearLayout tabs, ScrollView scroll,
                                 View hero, View prompts, View network, View mcp, View display) {
        String[] names = {"Setup", "Network", "Tools"};
        Runnable update = () -> {
            tabs.setVisibility(compact ? View.VISIBLE : View.GONE);
            hero.setVisibility(!compact || section == 0 ? View.VISIBLE : View.GONE);
            prompts.setVisibility(hero.getVisibility());
            network.setVisibility(!compact || section == 1 ? View.VISIBLE : View.GONE);
            mcp.setVisibility(!compact || section == 2 ? View.VISIBLE : View.GONE);
            display.setVisibility(mcp.getVisibility());
            for (int i = 0; i < tabs.getChildCount(); i++) {
                TextView tab = (TextView) tabs.getChildAt(i);
                boolean selected = i == section;
                tab.setSelected(selected);
                tab.setTextColor(selected ? AlpineUi.ICE : MUTED);
                tab.setBackground(AlpineUi.ripple(this, shape(selected ? 0xff142d45 : 0,
                        selected ? AlpineUi.BORDER_FROST : 0, 12), 12));
            }
        };
        for (int i = 0; i < names.length; i++) {
            int index = i;
            TextView tab = label(names[i], 14, MUTED);
            tab.setGravity(Gravity.CENTER);
            tab.setMinHeight(dp(PhoneUi.phone(this)?42:48));
            if(PhoneUi.phone(this)) PhoneUi.size(tab,13);
            PhoneUi.bold(tab);
            tab.setFocusable(true);
            tab.setOnClickListener(v -> {
                if (section == index) return;
                root.requestFocus();
                getSystemService(android.view.inputmethod.InputMethodManager.class)
                        .hideSoftInputFromWindow(root.getWindowToken(), 0);
                section = index;
                outputView.setVisibility(View.GONE);
                update.run();
                scroll.scrollTo(0, 0);
            });
            tabs.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
        }
        compact = getResources().getConfiguration().screenWidthDp < 600;
        update.run();
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            boolean narrow = r-l < dp(600);
            if (compact == narrow) return;
            if (poolInput.hasFocus()) section = 1;
            compact = narrow;
            update.run();
        });
    }

    private void pickModelDialog() {
        JailbreakManager jb = JailbreakManager.get(this);
        String[] models = JailbreakManager.FREE_MODELS;
        String[] labels = new String[models.length];
        int checked = 0;
        String cur = jb.selectedModel();
        for (int i = 0; i < models.length; i++) {
            if (models[i].equals(cur)) checked = i;
            String[] m = jb.mappedPrompt(models[i]);
            labels[i] = m[1] + "  (" + models[i] + ")";
        }
        new AlertDialog.Builder(this)
                .setTitle("Select free model")
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    jb.setModel(models[which], true);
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

    private void runRotate(boolean reset) {
        if (egressBusy) return;
        egressBusy = true;
        setButtonsEnabled();
        showOutput(reset ? "Resetting free usage & clearing session holds…" : "Rotating exit…");
        EgressManager.get(this).rotate(this, reset, new EgressManager.Listener() {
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
                    Toast.makeText(OpenCodePatchActivity.this, ok ? "Egress updated" : "Egress action failed",
                            Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void setButtonsEnabled() {
        boolean enabled = !applying && !egressBusy;
        applyButton.setEnabled(enabled);
        applyButton.setAlpha(enabled ? 1f : 0.5f);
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
            warpSwitch.setChecked(egress.warpEnabled());
            vscreenSwitch.setChecked(VScreenManager.get(this).isEnabled());
        } finally {
            bindingUi = false;
        }
        String[] mapped = jb.mappedPrompt(jb.selectedModel());
        modelButton.setText("Model: " + mapped[1] + " (" + jb.selectedModel() + ")  ▾");
        jbView.setText(jb.statusText());
        String pillText = egress.activeIndex() >= 0
                ? "Exit #" + (egress.activeIndex() + 1)
                : (egress.warpActive() && egress.warpEnabled() ? "WARP" : "Direct");
        egressPill.setText(pillText);
        egressView.setText(egress.activeStatus() + "\n" + egress.lastStatus());
        AlpineMcpServer mcp = AlpineMcpServer.get(this);
        int activeCustom = AlpineMcpServer.listCustomServers(this).size();
        int totalMcp = (mcp.enabled() ? 1 : 0) + activeCustom;
        if (mcpLinkBadge != null) {
            mcpLinkBadge.setText(totalMcp == 0 ? "Off" : (totalMcp + " active"));
            mcpLinkBadge.setTextColor(totalMcp == 0 ? MUTED : GREEN);
        }
        refreshVScreenInfo();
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
        if (vscreenFab != null) vscreenFab.onPause();
        VScreenManager.get(this).removeStateListener(vscreenListener);
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        finish();
    }
}
