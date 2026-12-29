package dev.aiwolfie.alpineterm;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.List;
import java.util.Locale;
import org.json.JSONObject;

/**
 * Dedicated MCP Servers management screen:
 * - Installed tab: Built-in alpine-bridge toggle, installed server switches (turn off/on), custom add.
 * - Repositories tab: Curated popular MCP servers catalog + GitHub/JSON custom repositories.
 */
public final class McpServersActivity extends Activity {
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
    private boolean showReposTab;
    private boolean bindingUi;

    private TextView headerBadge;
    private TextView tabInstalled, tabRepos;
    private LinearLayout installedPane, reposPane;
    private Switch builtinSwitch, analyzerSwitch;
    private TextView builtinSummary, analyzerSummary, runtimeNote, repoStatusView;
    private LinearLayout installedList, customReposContainer, builtinCatalogContainer;
    private EditText repoInput, catalogFilter;
    private TextView addRepoBtn;
    private String filterQuery = "";

    static void open(Activity activity) {
        activity.startActivity(new Intent(activity, McpServersActivity.class));
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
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

    private TextView pillButton(String text, int fill, int stroke, int color) {
        if (fill == ACCENT && stroke == 0) {
            TextView v = label(text, 13, 0xffffffff);
            v.setGravity(Gravity.CENTER);
            PhoneUi.bold(v);
            v.setClickable(true);
            v.setFocusable(true);
            v.setPadding(dp(14), dp(8), dp(14), dp(8));
            v.setBackground(AlpineUi.ripple(this, AlpineUi.primaryGradient(this, 20), 20));
            return v;
        }
        TextView v = label(text, 13, color);
        v.setGravity(Gravity.CENTER);
        PhoneUi.bold(v);
        v.setClickable(true);
        v.setFocusable(true);
        v.setPadding(dp(14), dp(8), dp(14), dp(8));
        int usedFill = fill == 0xff1e293b ? 0xff142235 : fill;
        int usedStroke = stroke == BORDER ? AlpineUi.BORDER_FROST : stroke;
        v.setBackground(new RippleDrawable(
                ColorStateList.valueOf(0x3365caff),
                shape(usedFill, usedStroke, 20),
                shape(Color.WHITE, 0, 20)));
        return v;
    }

    private LinearLayout card() {
        return AlpineUi.card(this);
    }

    private TextView glyphBadge(String glyph, int bg, int fg) {
        TextView icon = PhoneUi.regular(new TextView(this));
        icon.setText(glyph);
        PhoneUi.size(icon,12);
        icon.setTextColor(fg);
        PhoneUi.bold(icon);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(shape(bg, 0, 10));
        return icon;
    }

    private void styleSwitch(Switch sw) {
        AlpineUi.styleSwitch(sw);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFocusableInTouchMode(true);
        root.requestFocus();
        setContentView(root);

        // Toolbar
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(AlpineUi.SURFACE);
        bar.setPadding(dp(6), dp(4), dp(14), dp(4));
        root.addView(bar, -1, dp(56));

        TextView back = label("", 14, BLUE);
        Controls.back(back);
        back.setOnClickListener(v -> finish());
        bar.addView(back, dp(48), -1);

        TextView title = label("MCP servers", 19, INK);
        PhoneUi.bold(title);
        title.setPadding(dp(6), 0, 0, 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, -1, 1));

        headerBadge = label("Ready", 12, GREEN);
        headerBadge.setPadding(dp(10), dp(4), dp(10), dp(4));
        headerBadge.setBackground(shape(CARD, AlpineUi.BORDER_FROST, 20));
        bar.addView(headerBadge, -2, -2);

        root.addView(AlpineUi.hairline(this, 0));

        // Segmented Frost Capsule Tab Switcher (distinct Alpine styling)
        LinearLayout tabWrap = new LinearLayout(this);
        tabWrap.setBackgroundColor(AlpineUi.SURFACE);
        tabWrap.setPadding(dp(14), dp(8), dp(14), dp(10));
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setBackground(shape(FIELD, BORDER, 14));
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabs.addView(buildTab(true), new LinearLayout.LayoutParams(0, dp(36), 1));
        tabs.addView(buildTab(false), new LinearLayout.LayoutParams(0, dp(36), 1));
        tabWrap.addView(tabs, -1, -2);
        root.addView(tabWrap, -1, -2);

        View divider = new View(this);
        divider.setBackgroundColor(BORDER);
        root.addView(divider, -1, Math.max(1, dp(0.8f)));

        ScrollView scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(14), dp(12), dp(14), dp(36));
        scroll.addView(container);

        runtimeNote = label("", 12, AMBER);
        runtimeNote.setPadding(0, 0, 0, dp(10));
        runtimeNote.setLineSpacing(0, 1.2f);
        container.addView(runtimeNote, -1, -2);

        // Installed pane
        installedPane = new LinearLayout(this);
        installedPane.setOrientation(LinearLayout.VERTICAL);
        container.addView(installedPane, -1, -2);

        LinearLayout builtinCard = card();
        builtinCard.setBackground(AlpineUi.heroGradient(this, 18));
        installedPane.addView(builtinCard, -1, -2);

        LinearLayout biHeader = new LinearLayout(this);
        biHeader.setOrientation(LinearLayout.HORIZONTAL);
        biHeader.setGravity(Gravity.CENTER_VERTICAL);
        biHeader.addView(glyphBadge("⚡", 0xff162c44, BLUE), dp(34), dp(34));
        LinearLayout biText = new LinearLayout(this);
        biText.setOrientation(LinearLayout.VERTICAL);
        biText.setPadding(dp(10), 0, dp(8), 0);
        TextView biTitle = label("Built-in alpine-bridge", 15, INK);
        PhoneUi.bold(biTitle);
        biText.addView(biTitle);
        TextView biSub = label("Workspace, Android and virtual screen", 12, MUTED);
        biText.addView(biSub);
        biHeader.addView(biText, new LinearLayout.LayoutParams(0, -2, 1));

        builtinSwitch = new Switch(this);
        styleSwitch(builtinSwitch);
        builtinSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (bindingUi) return;
            AlpineMcpServer mcp = AlpineMcpServer.get(this);
            mcp.setEnabled(checked);
            new Thread(() -> {
                String err = mcp.syncConfig(getApplicationContext());
                main.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (err != null) Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                    refreshAll();
                });
            }, "alpine-mcp-toggle").start();
        });
        biHeader.addView(builtinSwitch, -2, -2);
        builtinCard.addView(biHeader, -1, -2);

        builtinSummary = label("", 12, MUTED);
        builtinSummary.setPadding(0, dp(8), 0, 0);
        builtinSummary.setLineSpacing(0, 1.2f);
        builtinCard.addView(builtinSummary, -1, -2);

        LinearLayout analyzerCard = card();
        LinearLayout.LayoutParams azLp = new LinearLayout.LayoutParams(-1, -2);
        azLp.topMargin = dp(12);
        installedPane.addView(analyzerCard, azLp);

        LinearLayout azHeader = new LinearLayout(this);
        azHeader.setOrientation(LinearLayout.HORIZONTAL);
        azHeader.setGravity(Gravity.CENTER_VERTICAL);
        azHeader.addView(glyphBadge("AZ", 0xff162940, AlpineUi.ICE), dp(34), dp(34));
        LinearLayout azText = new LinearLayout(this);
        azText.setOrientation(LinearLayout.VERTICAL);
        azText.setPadding(dp(10), 0, dp(8), 0);
        TextView azTitle = label("Built-in analyzer", 15, INK);
        PhoneUi.bold(azTitle);
        azText.addView(azTitle);
        TextView azSub = label("Dumps, ELF/APK inspection & Virtual Screen APK debug", 12, MUTED);
        azText.addView(azSub);
        azHeader.addView(azText, new LinearLayout.LayoutParams(0, -2, 1));

        analyzerSwitch = new Switch(this);
        styleSwitch(analyzerSwitch);
        analyzerSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (bindingUi) return;
            AlpineMcpServer mcp = AlpineMcpServer.get(this);
            mcp.setAnalyzerEnabled(checked);
            new Thread(() -> {
                String err = mcp.syncConfig(getApplicationContext());
                main.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (err != null) Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                    refreshAll();
                });
            }, "alpine-analyzer-toggle").start();
        });
        azHeader.addView(analyzerSwitch, -2, -2);
        analyzerCard.addView(azHeader, -1, -2);

        analyzerSummary = label("", 12, MUTED);
        analyzerSummary.setPadding(0, dp(8), 0, 0);
        analyzerSummary.setLineSpacing(0, 1.2f);
        analyzerCard.addView(analyzerSummary, -1, -2);

        TextView configuredLabel = label("Configured MCP servers", 13, MUTED);
        PhoneUi.bold(configuredLabel);
        configuredLabel.setPadding(dp(2), dp(16), 0, dp(8));
        installedPane.addView(configuredLabel, -1, -2);

        installedList = new LinearLayout(this);
        installedList.setOrientation(LinearLayout.VERTICAL);
        installedPane.addView(installedList, -1, -2);

        TextView addCustom = pillButton("+ Add custom MCP server", 0xff1e293b, BORDER, BLUE);
        addCustom.setOnClickListener(v -> showAddCustomDialog());
        LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(-1, dp(44));
        acLp.topMargin = dp(12);
        installedPane.addView(addCustom, acLp);

        // Repositories pane
        reposPane = new LinearLayout(this);
        reposPane.setOrientation(LinearLayout.VERTICAL);
        reposPane.setVisibility(View.GONE);
        container.addView(reposPane, -1, -2);

        LinearLayout addRepoCard = card();
        reposPane.addView(addRepoCard, -1, -2);

        TextView repoTitle = label("Add MCP repository", 15, INK);
        PhoneUi.bold(repoTitle);
        addRepoCard.addView(repoTitle);
        TextView repoSub = label("GitHub owner/repo or raw mcp-servers.json URL", 12, MUTED);
        repoSub.setPadding(0, dp(2), 0, dp(8));
        addRepoCard.addView(repoSub);

        repoInput = new EditText(this);
        repoInput.setHint("owner/repo or https://.../mcp-servers.json");
        repoInput.setHintTextColor(0xff475569);
        repoInput.setTextColor(INK);
        PhoneUi.size(repoInput,13);
        repoInput.setSingleLine(true);
        repoInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        repoInput.setBackground(shape(FIELD, BORDER, 12));
        repoInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        addRepoCard.addView(repoInput, -1, dp(44));

        addRepoBtn = pillButton("Add repository", ACCENT, 0, 0xffffffff);
        addRepoBtn.setOnClickListener(v -> addRepository());
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(-1, dp(42));
        arLp.topMargin = dp(10);
        addRepoCard.addView(addRepoBtn, arLp);

        repoStatusView = label("", 12, BLUE);
        repoStatusView.setPadding(0, dp(8), 0, 0);
        repoStatusView.setVisibility(View.GONE);
        addRepoCard.addView(repoStatusView, -1, -2);

        customReposContainer = new LinearLayout(this);
        customReposContainer.setOrientation(LinearLayout.VERTICAL);
        reposPane.addView(customReposContainer, -1, -2);

        LinearLayout popularCard = card();
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(-1, -2);
        pcLp.topMargin = dp(14);
        reposPane.addView(popularCard, pcLp);

        TextView popTitle = label("Popular & needed MCP servers", 15, INK);
        PhoneUi.bold(popTitle);
        popularCard.addView(popTitle);
        TextView popSub = label(McpRepoManager.builtinCatalog().size() + " curated servers · UI, ImGui, Android & dev tools · toggle ON/OFF", 12, MUTED);
        popSub.setPadding(0, dp(2), 0, dp(8));
        popularCard.addView(popSub);

        catalogFilter = new EditText(this);
        catalogFilter.setHint("Search MCP servers (e.g. figma, imgui, android, shadcn, sqlite)…");
        catalogFilter.setHintTextColor(0xff475569);
        catalogFilter.setTextColor(INK);
        PhoneUi.size(catalogFilter,13);
        catalogFilter.setSingleLine(true);
        catalogFilter.setBackground(shape(FIELD, BORDER, 12));
        catalogFilter.setPadding(dp(12), dp(8), dp(12), dp(8));
        catalogFilter.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                filterQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                renderBuiltinCatalog();
            }
        });
        LinearLayout.LayoutParams cfLp = new LinearLayout.LayoutParams(-1, dp(42));
        cfLp.bottomMargin = dp(10);
        popularCard.addView(catalogFilter, cfLp);

        builtinCatalogContainer = new LinearLayout(this);
        builtinCatalogContainer.setOrientation(LinearLayout.VERTICAL);
        popularCard.addView(builtinCatalogContainer, -1, -2);

        vscreenFab = VScreenFab.attach(this);
        selectTab(false);
    }

    private TextView buildTab(boolean isInstalled) {
        TextView lbl = label(isInstalled ? "Installed" : "Repositories", 13, MUTED);
        lbl.setGravity(Gravity.CENTER);
        PhoneUi.bold(lbl);
        lbl.setClickable(true);
        lbl.setFocusable(true);
        lbl.setOnClickListener(v -> selectTab(!isInstalled));
        if (isInstalled) tabInstalled = lbl;
        else tabRepos = lbl;
        return lbl;
    }

    private void selectTab(boolean repos) {
        showReposTab = repos;
        installedPane.setVisibility(repos ? View.GONE : View.VISIBLE);
        reposPane.setVisibility(repos ? View.VISIBLE : View.GONE);

        tabInstalled.setTextColor(repos ? MUTED : INK);
        tabInstalled.setBackground(repos ? null : shape(0xff162b45, AlpineUi.BORDER_FROST, 10));
        tabRepos.setTextColor(repos ? INK : MUTED);
        tabRepos.setBackground(repos ? shape(0xff162b45, AlpineUi.BORDER_FROST, 10) : null);
    }

    private void refreshAll() {
        bindingUi = true;
        try {
            AlpineMcpServer mcp = AlpineMcpServer.get(this);
            boolean builtinOn = mcp.enabled();
            boolean analyzerOn = mcp.analyzerEnabled();
            builtinSwitch.setChecked(builtinOn);
            builtinSummary.setText(mcp.statusSummary()
                    + "\nWorkspace · Source index, build diagnostics, snapshots, project notes and health checks"
                    + "\nAlpine: system_info, fetch, apk, apk_inspect, storage, clipboard, open_url, shell, read_file, write_file, grep, apps, notify"
                    + "\nAndroid & VScreen: android_shell, status, control, launch, screenshot, tap, swipe, type, key");

            analyzerSwitch.setChecked(analyzerOn);
            analyzerSummary.setText(mcp.analyzerStatusSummary()
                    + "\nTools · analyzer_dump (dump.cs/SDK summary, search, class_view)"
                    + "\nBinary · analyzer_binary (ELF .so, strings, APK manifest/ABIs)"
                    + "\nRuntime · analyzer_debug_app (runs target APK in Virtual Screen + logcat)");

            boolean hasNode = McpRepoManager.hasNode(this);
            boolean hasUvx = McpRepoManager.hasUvx(this);
            if (!hasNode || !hasUvx) {
                runtimeNote.setVisibility(View.VISIBLE);
                StringBuilder note = new StringBuilder();
                note.append("Remote MCP servers (Context7, DeepWiki, Grep.app, alpine-bridge, analyzer) work without extra tools.");
                if (!hasNode) note.append("\n• Node.js missing — install `nodejs npm` in Package Store or terminal for npx servers.");
                if (!hasUvx) note.append("\n• uvx missing — install `uv` for Python MCP servers.");
                runtimeNote.setText(note.toString());
            } else {
                runtimeNote.setVisibility(View.GONE);
            }

            List<AlpineMcpServer.ServerEntry> all = AlpineMcpServer.listAllServers(this);
            int activeCount = (builtinOn ? 1 : 0) + (analyzerOn ? 1 : 0);
            for (AlpineMcpServer.ServerEntry e : all) {
                if (e.enabled) activeCount++;
            }
            headerBadge.setText(activeCount == 0 ? "● Off" : "● " + activeCount + " active");
            headerBadge.setTextColor(activeCount == 0 ? MUTED : GREEN);

            renderInstalledList(all);
            renderCustomRepos();
            renderBuiltinCatalog();
        } finally {
            bindingUi = false;
        }
    }

    private void renderInstalledList(List<AlpineMcpServer.ServerEntry> all) {
        installedList.removeAllViews();
        if (all.isEmpty()) {
            LinearLayout empty = card();
            TextView msg = label("No extra MCP servers configured yet.\nInstall popular one-tap servers from the Repositories tab.", 13, MUTED);
            msg.setLineSpacing(0, 1.25f);
            empty.addView(msg);
            TextView browse = pillButton("Browse popular MCP servers  ›", ACCENT, 0, 0xffffffff);
            browse.setOnClickListener(v -> selectTab(true));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(-1, dp(42));
            bLp.topMargin = dp(10);
            empty.addView(browse, bLp);
            installedList.addView(empty, -1, -2);
            return;
        }

        for (int i = 0; i < all.size(); i++) {
            AlpineMcpServer.ServerEntry entry = all.get(i);
            LinearLayout c = new LinearLayout(this);
            c.setOrientation(LinearLayout.HORIZONTAL);
            c.setGravity(Gravity.CENTER_VERTICAL);
            c.setBackground(shape(CARD, BORDER, 14));
            c.setPadding(dp(12), dp(10), dp(10), dp(10));

            String g = entry.name.length() >= 2
                    ? entry.name.substring(0, 2).toUpperCase(Locale.ROOT)
                    : entry.name.toUpperCase(Locale.ROOT);
            boolean isRemote = "remote".equals(entry.type);
            c.addView(glyphBadge(g, isRemote ? 0xff1c2940 : 0xff2d2518, isRemote ? BLUE : AMBER), dp(34), dp(34));

            LinearLayout infoCol = new LinearLayout(this);
            infoCol.setOrientation(LinearLayout.VERTICAL);
            infoCol.setPadding(dp(10), 0, dp(8), 0);

            LinearLayout topLine = new LinearLayout(this);
            topLine.setOrientation(LinearLayout.HORIZONTAL);
            topLine.setGravity(Gravity.CENTER_VERTICAL);
            TextView nameView = label(entry.name, 14, INK);
            PhoneUi.bold(nameView);
            topLine.addView(nameView);

            TextView typeTag = label(" · " + (isRemote ? "Remote" : "Local") + (entry.enabled ? " · On" : " · Paused"),
                    11, entry.enabled ? GREEN : MUTED);
            topLine.addView(typeTag);
            infoCol.addView(topLine);

            TextView targetView = label(entry.target, 11, MUTED);
            targetView.setMaxLines(2);
            targetView.setEllipsize(TextUtils.TruncateAt.END);
            infoCol.addView(targetView);

            c.addView(infoCol, new LinearLayout.LayoutParams(0, -2, 1));

            Switch sw = new Switch(this);
            styleSwitch(sw);
            sw.setChecked(entry.enabled);
            sw.setOnCheckedChangeListener((btn, checked) -> {
                if (bindingUi) return;
                String err = AlpineMcpServer.setServerEnabled(this, entry.name, checked);
                if (err != null) Toast.makeText(this, err, Toast.LENGTH_SHORT).show();
                refreshAll();
            });
            c.addView(sw, -2, -2);

            TextView del = label("×", 18, 0xffff8a80);
            del.setGravity(Gravity.CENTER);
            del.setClickable(true);
            del.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("Remove " + entry.name + "?")
                    .setMessage("This removes it from OpenCode configuration.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Remove", (d, w) -> {
                        AlpineMcpServer.removeCustomServer(this, entry.name);
                        refreshAll();
                    })
                    .show());
            c.addView(del, dp(36), dp(36));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) lp.topMargin = dp(8);
            installedList.addView(c, lp);
        }
    }

    private void renderCustomRepos() {
        customReposContainer.removeAllViews();
        List<McpRepoManager.RepoEntry> repos = McpRepoManager.customRepos(this);
        for (McpRepoManager.RepoEntry repo : repos) {
            LinearLayout c = card();
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(14);
            customReposContainer.addView(c, lp);

            LinearLayout hdr = new LinearLayout(this);
            hdr.setOrientation(LinearLayout.HORIZONTAL);
            hdr.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout titleCol = new LinearLayout(this);
            titleCol.setOrientation(LinearLayout.VERTICAL);
            TextView title = label(repo.source, 15, INK);
            PhoneUi.bold(title);
            titleCol.addView(title);
            TextView sub = label(repo.items.size() + " MCP server(s)", 11, MUTED);
            titleCol.addView(sub);
            hdr.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1));

            TextView ref = label("↻", 18, BLUE);
            ref.setGravity(Gravity.CENTER);
            ref.setClickable(true);
            ref.setOnClickListener(v -> McpRepoManager.refreshRepo(this, repo, (ok, msg) -> main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                showRepoStatus(msg, ok);
                refreshAll();
            })));
            hdr.addView(ref, dp(38), dp(38));

            TextView del = label("×", 20, 0xffff8a80);
            del.setGravity(Gravity.CENTER);
            del.setClickable(true);
            del.setOnClickListener(v -> {
                McpRepoManager.removeRepo(this, repo.source);
                refreshAll();
            });
            hdr.addView(del, dp(38), dp(38));
            c.addView(hdr, -1, -2);

            for (McpRepoManager.CatalogItem item : repo.items) {
                renderCatalogRow(c, item, dp(10));
            }
        }
    }

    private void renderBuiltinCatalog() {
        builtinCatalogContainer.removeAllViews();
        List<McpRepoManager.CatalogItem> items = McpRepoManager.builtinCatalog();
        int shown = 0;
        for (int i = 0; i < items.size(); i++) {
            McpRepoManager.CatalogItem item = items.get(i);
            if (!filterQuery.isEmpty()
                    && !item.id.toLowerCase(Locale.ROOT).contains(filterQuery)
                    && !item.title.toLowerCase(Locale.ROOT).contains(filterQuery)
                    && !item.description.toLowerCase(Locale.ROOT).contains(filterQuery)
                    && !item.runtime.toLowerCase(Locale.ROOT).contains(filterQuery)) {
                continue;
            }
            renderCatalogRow(builtinCatalogContainer, item, shown == 0 ? 0 : dp(10));
            shown++;
        }
        if (shown == 0) {
            builtinCatalogContainer.addView(label("No matching MCP servers.", 13, MUTED), -1, -2);
        }
    }

    private void renderCatalogRow(LinearLayout parent, McpRepoManager.CatalogItem item, int topMarginPx) {
        boolean installed = AlpineMcpServer.isServerInstalled(this, item.id);
        boolean enabled = installed && AlpineMcpServer.isServerEnabled(this, item.id);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(shape(FIELD, BORDER, 12));
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(glyphBadge(item.glyph, item.badgeBg, item.badgeFg), dp(36), dp(36));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setPadding(dp(10), 0, 0, 0);
        TextView title = label(item.title, 15, INK);
        PhoneUi.bold(title);
        textCol.addView(title);
        TextView meta = label(item.id + " · " + item.runtime, 11, "remote".equals(item.type) ? GREEN : BLUE);
        textCol.addView(meta);
        top.addView(textCol, new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(top, -1, -2);

        TextView desc = label(item.description, 12, MUTED);
        desc.setPadding(0, dp(8), 0, dp(8));
        desc.setLineSpacing(0, 1.2f);
        box.addView(desc, -1, -2);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        View spacer = new View(this);
        actions.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));

        TextView viewBtn = label("View", 13, MUTED);
        viewBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        viewBtn.setClickable(true);
        viewBtn.setOnClickListener(v -> showCatalogDetails(item));
        actions.addView(viewBtn, -2, -2);

        if (installed) {
            TextView stateLbl = label(enabled ? "● On" : "○ Off", 12, enabled ? GREEN : MUTED);
            stateLbl.setPadding(dp(6), 0, dp(6), 0);
            actions.addView(stateLbl, -2, -2);

            Switch sw = new Switch(this);
            styleSwitch(sw);
            sw.setChecked(enabled);
            sw.setOnCheckedChangeListener((btn, checked) -> {
                if (bindingUi) return;
                String err = AlpineMcpServer.setServerEnabled(this, item.id, checked);
                if (err != null) Toast.makeText(this, err, Toast.LENGTH_SHORT).show();
                refreshAll();
            });
            actions.addView(sw, -2, -2);
        } else {
            TextView installBtn = pillButton("Install", ACCENT, 0, 0xffffffff);
            installBtn.setOnClickListener(v -> installCatalogItem(item));
            actions.addView(installBtn, -2, -2);
        }

        box.addView(actions, -1, -2);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = topMarginPx;
        parent.addView(box, lp);
    }

    private void installCatalogItem(McpRepoManager.CatalogItem item) {
        if (!item.envKey.isEmpty()) {
            EditText envIn = new EditText(this);
            envIn.setHint(item.envKey + " (optional, can leave blank)");
            envIn.setTextColor(INK);
            envIn.setHintTextColor(0xff64748b);
            envIn.setSingleLine(true);
            LinearLayout wrap = new LinearLayout(this);
            wrap.setPadding(dp(20), dp(10), dp(20), 0);
            wrap.addView(envIn, -1, -2);
            new AlertDialog.Builder(this)
                    .setTitle("Install " + item.title)
                    .setMessage("Target: " + item.target + "\n\nOptional environment variable:")
                    .setView(wrap)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Install", (d, w) -> {
                        try {
                            String val = envIn.getText().toString().trim();
                            JSONObject env = val.isEmpty() ? null : new JSONObject().put(item.envKey, val);
                            finishInstall(item, env);
                        } catch (Exception e) {
                            Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show();
                        }
                    })
                    .show();
            return;
        }
        finishInstall(item, null);
    }

    private void finishInstall(McpRepoManager.CatalogItem item, JSONObject env) {
        String target = item.target;
        if ("rea".equals(item.id)) {
            java.io.File bin = new java.io.File(getFilesDir(), "rootfs/usr/local/bin/rea");
            if (bin.exists()) target = "rea --mcp";
        }
        String err = AlpineMcpServer.saveCustomServer(
                this, item.id, "remote".equals(item.type), target, env);
        if (err != null) {
            Toast.makeText(this, err, Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, item.title + " installed & enabled", Toast.LENGTH_SHORT).show();
        refreshAll();
    }

    private void showCatalogDetails(McpRepoManager.CatalogItem item) {
        new AlertDialog.Builder(this)
                .setTitle(item.title)
                .setMessage("ID: " + item.id
                        + "\nType: " + item.runtime
                        + "\n\n" + item.description
                        + "\n\nEndpoint / Command:\n" + item.target)
                .setNegativeButton("Close", null)
                .setPositiveButton(AlpineMcpServer.isServerInstalled(this, item.id) ? "Remove" : "Install", (d, w) -> {
                    if (AlpineMcpServer.isServerInstalled(this, item.id)) {
                        AlpineMcpServer.removeCustomServer(this, item.id);
                        refreshAll();
                    } else {
                        installCatalogItem(item);
                    }
                })
                .show();
    }

    private void showAddCustomDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(4));

        EditText nameIn = new EditText(this);
        nameIn.setHint("Server name (e.g. context7)");
        nameIn.setTextColor(INK);
        nameIn.setHintTextColor(0xff64748b);
        nameIn.setSingleLine(true);
        box.addView(nameIn, -1, -2);

        Switch remoteSw = new Switch(this);
        styleSwitch(remoteSw);
        remoteSw.setText("Remote HTTP/SSE URL (off = local command)");
        remoteSw.setTextColor(INK);
        remoteSw.setChecked(true);
        box.addView(remoteSw, -1, dp(44));

        EditText targetIn = new EditText(this);
        targetIn.setHint("https://mcp.example.com/mcp");
        targetIn.setTextColor(INK);
        targetIn.setHintTextColor(0xff64748b);
        targetIn.setSingleLine(true);
        remoteSw.setOnCheckedChangeListener((b, isRemote) ->
                targetIn.setHint(isRemote ? "https://mcp.example.com/mcp" : "npx -y @modelcontextprotocol/server-memory"));
        box.addView(targetIn, -1, -2);

        new AlertDialog.Builder(this)
                .setTitle("Add custom MCP server")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    String err = AlpineMcpServer.saveCustomServer(
                            this, nameIn.getText().toString(), remoteSw.isChecked(), targetIn.getText().toString());
                    if (err != null) {
                        Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, "Saved MCP server", Toast.LENGTH_SHORT).show();
                        refreshAll();
                    }
                })
                .show();
    }

    private void addRepository() {
        String raw = repoInput.getText().toString().trim();
        addRepoBtn.setEnabled(false);
        addRepoBtn.setAlpha(0.55f);
        showRepoStatus("Fetching repository manifest…", true);
        McpRepoManager.addRepo(this, raw, (ok, msg) -> main.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            addRepoBtn.setEnabled(true);
            addRepoBtn.setAlpha(1f);
            showRepoStatus(msg, ok);
            if (ok) repoInput.setText("");
            refreshAll();
        }));
    }

    private void showRepoStatus(String msg, boolean ok) {
        repoStatusView.setVisibility(View.VISIBLE);
        repoStatusView.setText(msg);
        repoStatusView.setTextColor(ok ? GREEN : 0xffff8a80);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAll();
        if (vscreenFab != null) vscreenFab.onResume();
    }

    @Override
    protected void onPause() {
        if (vscreenFab != null) vscreenFab.onPause();
        super.onPause();
    }
}
