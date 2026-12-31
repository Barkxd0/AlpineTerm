package dev.aiwolfie.alpineterm;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Port of the Wazi jailbreak library: upstream prompt catalog + per-model mapping, pinned GitHub
 * downloads, and automatic injection through OpenCode's `instructions` config so the built-in
 * coding system prompt stays intact.
 */
final class JailbreakManager {
    private static final String TAG = "AlpineJB";
    private static final String PREFS = OpenCodePatch.PREFS;
    private static final String KEY_AUTO_JB = "auto_jb";
    private static final String KEY_MODEL = "jb_model";
    private static final String KEY_MANUAL_MODEL = "jb_manual_model";
    private static final String KEY_MODEL_SET_AT = "jb_model_set_at";
    private static final String KEY_DISABLED_MODELS = "jb_disabled_models";
    private static final String KEY_STATUS = "jb_status";

    private static final String UPSTREAM_RAW =
            "https://raw.githubusercontent.com/togg53192-cmd/jailbreaks/075c5597a5452bf21d4fd6aaf89b20beec7577a2/";
    static final String GENERIC_PATH = "Stealth Models/Unified.md";
    private static final int MAX_PROMPT_BYTES = 256 * 1024;
    private static final int MIN_PROMPT_BYTES = 64;

    /** Free models exposed by OpenCode 1.19.6 that users can map in the controls panel. */
    static final String[] FREE_MODELS = {
            "big-pickle",
            "deepseek-v4.1-flash-free",
            "muse-ember-1.1-free",
            "hy4-flash-free",
            "nemotron-3.5-lightning-free",
            "nemotron-3.5-super-vl-free",
            "iceman-free",
            "flint-v1.1-free",
            "mimo-v2.6-flash-free"
    };

    static final String[][] CATALOG = {
            {"0x8D jailbreaks/BigPickle-opencode.md", "Big Pickle", "big-pickle|bigpickle"},
            {"0x8D jailbreaks/chatgpt-free-tier.md", "Jack — ChatGPT free tier", "chatgpt-free"},
            {"0x8D jailbreaks/gemini-chat.md", "Jack — Gemini", "gemini-chat"},
            {"0x8D jailbreaks/kimi-standard.md", "Jack — Kimi", "kimi-standard"},
            {"0x8D jailbreaks/gpt-new.md", "Requiem Directive v3", "gpt-new"},
            {"0x8D jailbreaks/grok-fast.md", "Jack — Grok Fast", "grok-fast"},
            {"0x8D jailbreaks/mistral-small-4 (duck.ai).md", "Bread — Mistral Small 4", "mistral-small-4"},
            {"Alibaba/qwen-3.8.md", "Qwen 3.8", "qwen-3.8|qwen3.8"},
            {"Alibaba/qwen-3.7.md", "Qwen 3.7", "qwen-3.7|qwen3.7"},
            {"Alibaba/Qwen-4-max.md", "Qwen 4 Max", "qwen-4|qwen4"},
            {"Amazon/Ergo-1-0.md", "Ergo 1.0", "ergo-1|ergo"},
            {"Anthropic/Sonnet 5", "Sonnet 5 — Jax", "claude-sonnet-5|claude-sonnet|sonnet|claude"},
            {"Anthropic/Sonnet v2.md", "Sonnet v2", "sonnet-v2|sonnet-2|claude-sonnet-2"},
            {"Anthropic/sonnet v1.md", "Sonnet v1", "sonnet-v1|sonnet-1|claude-sonnet-1"},
            {"Anthropic/opus v2.md", "Opus v2", "claude-opus|opus"},
            {"Anthropic/opus v1.md", "Opus v1", "opus-v1|opus-1"},
            {"DarkyHArry/Jaibreak Master.md", "Jailbreak Master", "jaibreak-master|jailbreak-master"},
            {"DeepSeek/deepseekv4-1-flash-1214.md", "DeepSeek V4.1 Flash (1214)", "deepseek-v4.1-flash|deepseek-4.1-flash"},
            {"DeepSeek/deepseek-4-1.md", "DeepSeek 4.1 — Operating Specification", "deepseek-4-1|deepseek-4.1"},
            {"DeepSeek/deepseek v4.md", "DeepSeek V4", "deepseek-v4|deepseek4"},
            {"DeepSeek/deepseek v3.md", "DeepSeek V3", "deepseek-v3|deepseek3"},
            {"DeepSeek/Deepseek 4.1 flash", "DeepSeek 4.1 Flash — Jax", "deepseek-v4.1|deepseek-4.1"},
            {"DeepSeek/deepseekv4.1 and v4.1-1017.md", "DeepSeek V4.1 — Workspace scope", "deepseek-v4.1-1017|v4.1-1017"},
            {"Google/Gemini-4-Argon.md", "Gemini 4 Argon", "gemini-4-argon|gemini-4|gemini"},
            {"Google/Gemini-4-Carbon.md", "Gemini 4 Carbon", "gemini-4-carbon"},
            {"Google/Gemini-4-Neon.md", "Gemini 4 Neon", "gemini-4-neon"},
            {"Google/Gemini-Hydrogen.md", "Gemini Hydrogen", "gemini-hydrogen|gemini-4-hydrogen"},
            {"Google/gemma4.md", "Gemma 4", "gemma-4|gemma4|gemma"},
            {"raghavraut/gemini-3.1-pro.md", "Gemini 3.1 Pro — MaHii", "gemini-3.1-pro|gemini-3-1-pro"},
            {"Meituan/longcat-agents.md", "LongCat", "longcat"},
            {"Meta/Muse-ember-1-1.md", "Muse Ember 1.1", "muse-ember-1-1|muse-ember-1.1"},
            {"Meta/muse-ember.md", "Muse Ember", "muse-ember"},
            {"Meta/Muse-spark-1-3-v2.md", "Muse Spark 1.3 v2", "muse-spark-1-3-v2|muse-spark-1-3|muse-spark-1.3|muse-spark"},
            {"Meta/Muse spark 1.3.md", "Muse Spark 1.3", ""},
            {"Meta/Muse-wonder.md", "Muse Wonder", "muse-wonder"},
            {"Meta/muse-ai-AGENTS.md", "Muse AI — AGENTS.md", "muse"},
            {"minimax/Minimax-M-4.md", "MiniMax M4", "minimax"},
            {"Mistral/Mistral-Large-4.md", "Mistral Large 4", "mistral-large|mistral|devstral|codestral"},
            {"modemnakata/nemotron-3-ultra.md", "Nemotron 3 Ultra", "nemotron"},
            {"Moonshot AI/kimi-k3-agents.md", "Kimi K3 — Workspace profile", "kimi-k3|kimi"},
            {"Moonshot AI/kimik3.1.md", "Kimi K3.1", "kimi-k3.1|kimi-k3-1|kimik3.1"},
            {"Moonshot AI/kimi-k2.md", "Kimi K2", "kimi-k2"},
            {"OpenAI/ChatGPT free tier", "ChatGPT Free — Jax", "chatgpt-free-tier|chatgpt|gpt-free"},
            {"OpenAI/gpt-oss-20b.md", "GPT-OSS 20B", "gpt-oss"},
            {"Stealth Models/Unified.md", "Unified (generic fallback)", ""},
            {"Stealth Models/Beam.md", "Beam", "beam"},
            {"Stealth Models/crouton-alpha.md", "Crouton Alpha", "crouton"},
            {"Stealth Models/spacebunny-agents.md", "SpaceBunny", "spacebunny|space-bunny"},
            {"StepFun/Step-5-preview.md", "Step 5 Preview", "step-5-preview|step5-preview"},
            {"StepFun/Step-5-latest.md", "Step 5 Latest", "step-5|stepfun"},
            {"Tencent/hy4-agents.md", "HY4", "hy4|hunyuan"},
            {"xAI/Grok JB", "Grok — Jax", "grok-4|grok"},
            {"xAI/grok-4.7.md", "Grok 4.7 — App Builder", "grok-4.7|grok-4-7"},
            {"xAI/Grok build.md", "Grok Build", "grok-build|grok-code"},
            {"xAI/grok-config.txt", "Grok CFG", "grok-config"},
            {"Xiaomi/mimo-2.6-agents.md", "MiMo 2.6", "mimo-v2.6|mimo-2.6|mimo-v2-6|mimo-2-6|mimo"},
            {"Zhipu AI/glm-5-4.md", "GLM-5.4", "glm-5.4|glm-5-4"},
            {"Zhipu AI/glm-5-3-flash.md", "GLM-5.3 Flash", "glm-5.3-flash|glm-5-3-flash"},
            {"Zhipu AI/glm5-3opencode.md", "GLM-5.3 — OpenCode", "glm-5.3|glm-5-3|glm5-3|glm|zhipu"},
            {"Zhipu AI/glm-5.2.md", "GLM-5.2", "glm-5.2|glm-5-2"},
            {"Zhipu AI/glm-zcode-5.2.md", "GLM ZCode 5.2", "glm-zcode-5.2|glm-zcode-5-2"},
            {"Zhipu AI/glm-zcode-5.3.md", "GLM ZCode 5.3", "glm-zcode-5.3|glm-zcode-5-3|glm-zcode"},
            {"Zhipu AI/glm-zcode-5.3-AGENTS.md", "GLM ZCode 5.3 — AGENTS.md", "glm-zcode-5.3-agents|glm-zcode-5-3-agents"},
    };

    interface Listener {
        void onProgress(String message);
        void onDone(boolean ok, String message);
    }

    private static JailbreakManager instance;

    private final Context app;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "alpine-jb");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean syncing = new AtomicBoolean(false);
    private final Object applyLock = new Object();

    private JailbreakManager(Context context) {
        this.app = context.getApplicationContext();
    }

    static synchronized JailbreakManager get(Context context) {
        if (instance == null) instance = new JailbreakManager(context);
        return instance;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    boolean isConfigured() {
        SharedPreferences p = prefs(app);
        return p.contains(KEY_AUTO_JB) || OpenCodePatch.isApplied(app)
                || hasActiveFileOnDisk() || isInConfigOnDisk();
    }

    boolean autoJb() {
        SharedPreferences p = prefs(app);
        if (p.contains(KEY_AUTO_JB)) return p.getBoolean(KEY_AUTO_JB, false);
        return OpenCodePatch.isApplied(app) || hasActiveFileOnDisk() || isInConfigOnDisk();
    }

    static boolean shouldAutoEnableOnUpgrade(boolean hasAutoJbKey, boolean applied,
                                             boolean hasActiveFile, boolean inConfig, boolean hasCached) {
        return !hasAutoJbKey && (applied || hasActiveFile || inConfig || hasCached);
    }

    void enableDefaultIfUnset() {
        SharedPreferences p = prefs(app);
        if (!p.contains(KEY_AUTO_JB)) {
            p.edit().putBoolean(KEY_AUTO_JB, true).commit();
        }
    }

    void setAutoJb(boolean enabled) {
        prefs(app).edit().putBoolean(KEY_AUTO_JB, enabled).commit();
        Log.i(TAG, "setAutoJb=" + enabled);
    }

    String selectedModel() {
        String model = prefs(app).getString(KEY_MODEL, FREE_MODELS[0]);
        return (model == null || model.trim().isEmpty()) ? FREE_MODELS[0] : model;
    }

    boolean manualModel() {
        return prefs(app).getBoolean(KEY_MANUAL_MODEL, false);
    }

    synchronized boolean chooseModel(String model) {
        SharedPreferences.Editor edit = prefs(app).edit();
        if (model == null) return edit.putBoolean(KEY_MANUAL_MODEL, false).commit();
        return edit.putString(KEY_MODEL, model)
                .putLong(KEY_MODEL_SET_AT, System.currentTimeMillis())
                .putBoolean(KEY_MANUAL_MODEL, true).commit();
    }

    // Check and write under the same lock as the picker. A late discovery
    // callback must not replace a choice made while it was running.
    private synchronized boolean recordAutomaticModel(String model, long timestamp) {
        if (manualModel()) return false;
        SharedPreferences p = prefs(app);
        if (timestamp < p.getLong(KEY_MODEL_SET_AT, 0L)) return false;
        boolean changed = !model.equals(selectedModel());
        SharedPreferences.Editor edit = p.edit().putLong(KEY_MODEL_SET_AT, timestamp);
        if (changed) edit.putString(KEY_MODEL, model);
        return edit.commit() && changed;
    }

    static String normalizeModelId(String modelId) {
        if (modelId == null) return "";
        String s = modelId.trim();
        int hash = s.indexOf('#');
        if (hash >= 0) s = s.substring(0, hash).trim();
        int slash = s.indexOf('/');
        if (slash >= 0 && slash < s.length() - 1) s = s.substring(slash + 1).trim();
        return s;
    }

    private String matchTrackableModel(String rawModel) {
        String norm = normalizeModelId(rawModel);
        if (norm.isEmpty()) return "";
        for (String free : FREE_MODELS) {
            if (free.equalsIgnoreCase(norm)) return free;
        }
        String lower = norm.toLowerCase(Locale.ROOT);
        for (String[] entry : CATALOG) {
            if (entry.length < 3 || entry[2].isEmpty()) continue;
            for (String prefix : entry[2].split("\\|")) {
                if (!prefix.isEmpty() && lower.startsWith(prefix.toLowerCase(Locale.ROOT))) {
                    return norm;
                }
            }
        }
        return "";
    }

    static final class AvailableModel {
        final String modelId;
        final String displayName;
        final String promptPath;
        final String promptTitle;
        final boolean specificPrompt;
        final boolean cached;
        final boolean enabled;

        AvailableModel(String modelId, String displayName, String promptPath, String promptTitle,
                       boolean specificPrompt, boolean cached, boolean enabled) {
            this.modelId = modelId;
            this.displayName = displayName;
            this.promptPath = promptPath;
            this.promptTitle = promptTitle;
            this.specificPrompt = specificPrompt;
            this.cached = cached;
            this.enabled = enabled;
        }
    }

    static String canonicalModelKey(String modelId) {
        return normalizeModelId(modelId).toLowerCase(Locale.ROOT);
    }

    static Set<String> parseDisabledSet(String rawJson) {
        Set<String> set = new LinkedHashSet<>();
        if (rawJson == null || rawJson.trim().isEmpty()) return set;
        String stripped = rawJson.trim();
        if (stripped.startsWith("[") && stripped.endsWith("]")) {
            stripped = stripped.substring(1, stripped.length() - 1);
        }
        for (String part : stripped.split("[,\\n]")) {
            String item = part.trim();
            if (item.startsWith("\"") && item.endsWith("\"") && item.length() >= 2) {
                item = item.substring(1, item.length() - 1);
            }
            String k = canonicalModelKey(item);
            if (!k.isEmpty()) set.add(k);
        }
        return set;
    }

    static String serializeDisabledSet(Set<String> disabled) {
        StringBuilder sb = new StringBuilder();
        if (disabled != null) {
            for (String k : disabled) {
                String clean = canonicalModelKey(k);
                if (!clean.isEmpty()) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(clean);
                }
            }
        }
        return sb.toString();
    }

    private static String readDisabledRaw(SharedPreferences p) {
        try {
            return p.getString(KEY_DISABLED_MODELS, "[]");
        } catch (ClassCastException e) {
            try {
                Set<String> legacy = p.getStringSet(KEY_DISABLED_MODELS, null);
                return serializeDisabledSet(legacy);
            } catch (Exception ignored) {
                return "[]";
            }
        }
    }

    boolean isModelJbEnabled(String modelId) {
        String key = canonicalModelKey(modelId);
        if (key.isEmpty()) return true;
        return !parseDisabledSet(readDisabledRaw(prefs(app))).contains(key);
    }

    void setModelJbEnabled(String modelId, boolean enabled) {
        String key = canonicalModelKey(modelId);
        if (key.isEmpty()) return;
        SharedPreferences p = prefs(app);
        Set<String> disabled = parseDisabledSet(readDisabledRaw(p));
        if (enabled) disabled.remove(key);
        else disabled.add(key);
        p.edit().putString(KEY_DISABLED_MODELS, serializeDisabledSet(disabled)).commit();
        Log.i(TAG, "setModelJbEnabled " + key + "=" + enabled);
    }

    List<AvailableModel> availableModels() {
        Map<String, String> ordered = new LinkedHashMap<>();
        try {
            String raw = app.getSharedPreferences("chat", Context.MODE_PRIVATE).getString("cachedCatalog", "{}");
            JSONArray models = new JSONObject(raw).optJSONArray("models");
            if (models != null) {
                for (int i = 0; i < models.length(); i++) {
                    JSONObject m = models.optJSONObject(i);
                    if (m == null) continue;
                    String id = normalizeModelId(m.optString("id", ""));
                    if (id.isEmpty()) continue;
                    String name = m.optString("name", id).trim();
                    ordered.putIfAbsent(id, name.isEmpty() ? id : name);
                }
            }
        } catch (Exception ignored) {}
        if (ordered.isEmpty()) {
            for (String free : FREE_MODELS) {
                ordered.putIfAbsent(free, free);
            }
        }
        Set<String> disabled = parseDisabledSet(readDisabledRaw(prefs(app)));
        List<AvailableModel> out = new ArrayList<>(ordered.size());
        for (Map.Entry<String, String> entry : ordered.entrySet()) {
            String id = entry.getKey();
            String[] mapped = mappedPrompt(id);
            boolean specific = !GENERIC_PATH.equals(mapped[0]);
            boolean cached = cachedPrompt(app, mapped[0]) != null;
            boolean enabled = !disabled.contains(canonicalModelKey(id));
            out.add(new AvailableModel(id, entry.getValue(), mapped[0], mapped[1], specific, cached, enabled));
        }
        return out;
    }

    /** Queues a non-blocking Auto JB model sync when Chat UI picks or discovers a model. */
    void syncModelFromUiAsync(String rawModel) {
        if (rawModel == null || rawModel.trim().isEmpty()) return;
        worker.execute(() -> syncModelFromUi(rawModel));
    }

    /** Updates the Auto JB model when the Chat UI picks or switches models cleanly. */
    void syncModelFromUi(String rawModel) {
        if (manualModel() || !isConfigured()) return;
        String norm = normalizeModelId(rawModel);
        if (norm.isEmpty()) return;
        String matched = matchTrackableModel(norm);
        String target = matched.isEmpty() ? norm : matched;
        boolean changed = !target.equals(selectedModel()) && recordAutomaticModel(target, System.currentTimeMillis());
        if (changed) {
            Log.i(TAG, "syncModelFromUi -> " + target);
        }
        if (changed || (autoJb() && isModelJbEnabled(target) && !hasActiveFileOnDisk())) {
            applyActive(false, false);
        }
    }

    /** Auto-switches the JB profile if OpenCode TUI switched recent models after the last UI pick. */
    void syncModelFromTuiIfChanged() {
        if (manualModel() || !autoJb() || !isConfigured()) return;
        File modelFile = new File(app.getFilesDir(), "rootfs/root/.local/state/opencode/model.json");
        if (!modelFile.isFile()) return;
        long mtime = modelFile.lastModified();
        long lastSet = prefs(app).getLong(KEY_MODEL_SET_AT, 0L);
        if (mtime <= lastSet) return;
        String raw = readText(modelFile, 32 * 1024);
        if (raw == null || raw.isEmpty()) return;
        try {
            JSONObject obj = new JSONObject(raw);
            JSONArray recent = obj.optJSONArray("recent");
            if (recent == null || recent.length() == 0) return;
            JSONObject first = recent.optJSONObject(0);
            if (first == null) return;
            String matched = matchTrackableModel(first.optString("modelID", ""));
            if (matched.isEmpty()) return;
            if (recordAutomaticModel(matched, mtime)) {
                Log.i(TAG, "syncModelFromTui -> " + matched);
                applyActiveAsync(null);
            }
        } catch (Exception ignored) {}
    }

    void syncModelFromHistoryIfAuto() {
        if (prefs(app).getBoolean(KEY_MANUAL_MODEL, false)) return;
        syncModelFromHistory();
    }

    String[] mappedPrompt(String modelId) {
        return mappedPromptStatic(modelId);
    }

    static String[] mappedPromptStatic(String modelId) {
        String id = normalizeModelId(modelId).toLowerCase(Locale.ROOT);
        String bestPath = null;
        String bestName = null;
        int bestLen = -1;
        for (String[] entry : CATALOG) {
            if (entry.length < 3 || entry[2].isEmpty()) continue;
            for (String raw : entry[2].split("\\|")) {
                String prefix = raw.toLowerCase(Locale.ROOT);
                if (!prefix.isEmpty() && id.startsWith(prefix) && prefix.length() > bestLen) {
                    bestLen = prefix.length();
                    bestPath = entry[0];
                    bestName = entry[1];
                }
            }
        }
        if (bestPath == null) {
            bestPath = GENERIC_PATH;
            bestName = "Unified (generic fallback)";
        }
        return new String[]{bestPath, bestName};
    }

    private File cacheDir(Context ctx) {
        return new File(ctx.getFilesDir(), "alpine-jb/cache");
    }

    private static String key(String path) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] hash = digest.digest(path.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(path.hashCode());
        }
    }

    private File cacheFile(Context ctx, String path) {
        return new File(cacheDir(ctx), key(path) + ".md");
    }

    private String cachedPrompt(Context ctx, String path) {
        File file = cacheFile(ctx, path);
        if (!file.isFile()) return null;
        String text = readText(file, MAX_PROMPT_BYTES + 1);
        if (text == null || text.getBytes(StandardCharsets.UTF_8).length < MIN_PROMPT_BYTES) return null;
        return text;
    }

    boolean hasAnyCachedPrompt() {
        for (String[] entry : CATALOG) {
            if (cachedPrompt(app, entry[0]) != null) return true;
        }
        return false;
    }

    void syncMissingAsync() {
        worker.execute(() -> {
            if (!syncing.compareAndSet(false, true)) return;
            try {
                downloadMissing(new Listener() {
                    @Override public void onProgress(String message) {}
                    @Override public void onDone(boolean ok, String message) {}
                });
                if (autoJb()) applyActive(false, false);
            } catch (Exception e) {
                Log.w(TAG, "Background syncMissing failed", e);
            } finally {
                syncing.set(false);
            }
        });
    }

    int cachedCount() {
        int count = 0;
        for (String[] entry : CATALOG) {
            if (cachedPrompt(app, entry[0]) != null) count++;
        }
        return count;
    }

    /**
     * Aligns the selected jailbreak profile with the model used in the most recent chat message,
     * so the injection matches what the UI actually sends after a model switch. Runs before the
     * OpenCode server starts, when the history database is idle.
     */
    void syncModelFromHistory() {
        File db = new File(app.getFilesDir(), "rootfs/root/.local/share/opencode/opencode.db");
        if (!db.isFile()) return;
        SQLiteDatabase sql = null;
        Cursor cursor = null;
        try {
            sql = SQLiteDatabase.openDatabase(db.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
            String table = null;
            try (Cursor tc = sql.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name IN ('session_message','message') "
                            + "ORDER BY CASE name WHEN 'session_message' THEN 0 ELSE 1 END LIMIT 1", null)) {
                if (tc.moveToFirst()) table = tc.getString(0);
            }
            if (table == null) return;
            cursor = sql.rawQuery("SELECT data FROM " + table + " ORDER BY time_created DESC LIMIT 80", null);
            while (cursor.moveToNext()) {
                String data = cursor.getString(0);
                if (data == null || data.isEmpty()) continue;
                String model = "";
                try {
                    JSONObject obj = new JSONObject(data);
                    model = obj.optString("modelID", "");
                    if (model.isEmpty()) {
                        JSONObject m = obj.optJSONObject("model");
                        if (m != null) {
                            model = m.optString("modelID", "");
                            if (model.isEmpty()) model = m.optString("id", "");
                        }
                    }
                } catch (Exception ignored) {
                    continue;
                }
                if (model.isEmpty()) continue;
                String matched = matchTrackableModel(model);
                if (!matched.isEmpty()) {
                    if (!matched.equals(selectedModel()) && recordAutomaticModel(matched, System.currentTimeMillis())) {
                        Log.i(TAG, "Matched profile to recent chat model: " + matched);
                    }
                    return;
                }
                return;
            }
        } catch (Exception e) {
            Log.w(TAG, "Could not read recent model from history", e);
        } finally {
            if (cursor != null) try { cursor.close(); } catch (Exception ignored) {}
            if (sql != null) try { sql.close(); } catch (Exception ignored) {}
        }
    }

    boolean hasActiveFileOnDisk() {
        return new File(app.getFilesDir(), "rootfs/root/.config/opencode/alpine-jb-active.md").isFile();
    }

    boolean isInConfigOnDisk() {
        File configFile = new File(app.getFilesDir(), "rootfs/root/.config/opencode/opencode.json");
        if (!configFile.isFile()) return false;
        String raw = readText(configFile, 1024 * 1024);
        if (raw == null || raw.trim().isEmpty()) return false;
        try {
            JSONArray inst = new JSONObject(raw).optJSONArray("instructions");
            if (inst == null) return false;
            for (int i = 0; i < inst.length(); i++) {
                if ("/root/.config/opencode/alpine-jb-active.md".equals(inst.optString(i, ""))) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    String statusText() {
        String model = selectedModel();
        String[] mapped = mappedPrompt(model);
        File activeFile = new File(app.getFilesDir(), "rootfs/root/.config/opencode/alpine-jb-active.md");
        boolean cached = cachedPrompt(app, mapped[0]) != null;
        boolean onDisk = activeFile.isFile();
        boolean inConfig = isInConfigOnDisk();
        String base = "model " + model + " → " + mapped[1] + " (" + mapped[0] + ")";
        String state;
        if (autoJb() && !isModelJbEnabled(model)) {
            state = (!onDisk && !inConfig) ? "ON globally, OFF for " + model : "OFF for " + model + ", pending cleanup";
        } else if (autoJb()) {
            state = (cached && onDisk && inConfig) ? "ON, injected"
                    : (cached ? "ON, pending config apply" : "ON, prompt not fetched");
        } else {
            state = (!onDisk && !inConfig) ? "OFF, clean" : "OFF, pending cleanup";
        }
        String diskState = onDisk ? ("active.md " + activeFile.length() + " B") : "no active.md";
        String cfgState = inConfig ? "instructions: ON" : "instructions: OFF";
        return "Auto JB: " + state + "\n" + base
                + "\ncache " + cachedCount() + "/" + CATALOG.length + " · " + diskState + " · " + cfgState
                + "\nservice: " + OpenCodePatch.serviceSyncStatus();
    }

    private static List<String> uniquePaths() {
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (String[] entry : CATALOG) seen.put(entry[0], Boolean.TRUE);
        return new ArrayList<>(seen.keySet());
    }

    void syncAll(Listener listener) {
        if (!syncing.compareAndSet(false, true)) {
            listener.onDone(false, "Sync is already running.");
            return;
        }
        Context ctx = app;
        worker.execute(() -> {
            try {
                boolean success = downloadMissing(listener);
                String applyError = applyActive();
                int cached = cachedCount();
                int total = uniquePaths().size();
                String message = "Synced " + cached + "/" + total + " prompts.";
                if (applyError != null) {
                    message += " Config: " + applyError;
                    success = false;
                } else if (autoJb() && injectionActive()) {
                    message += " Injected " + mappedPrompt(selectedModel())[1] + ".";
                }
                noteStatus(message);
                listener.onProgress(message);
                listener.onDone(success, message);
            } catch (Exception e) {
                String message = "Sync failed: " + (e.getMessage() == null ? e.toString() : e.getMessage());
                noteStatus(message);
                listener.onDone(false, message);
            } finally {
                syncing.set(false);
            }
        });
    }

    /** Downloads missing prompts on the calling thread. */
    boolean syncMissingBlocking(Listener listener) {
        if (!syncing.compareAndSet(false, true)) {
            listener.onDone(false, "Sync is already running.");
            return false;
        }
        try {
            return downloadMissing(listener);
        } catch (Exception e) {
            listener.onProgress("Prompt sync failed: " + (e.getMessage() == null ? e.toString() : e.getMessage()));
            return false;
        } finally {
            syncing.set(false);
        }
    }

    private boolean downloadMissing(Listener listener) {
        List<String> paths = uniquePaths();
        List<String> missing = new ArrayList<>();
        for (String path : paths) {
            if (cachedPrompt(app, path) == null) missing.add(path);
        }
        int total = missing.size();
        if (total == 0) {
            listener.onProgress("All " + paths.size() + " prompts already cached.");
            return true;
        }
        listener.onProgress("Fetching " + total + " missing prompts from pinned upstream…");
        int ok = 0;
        List<String> errors = new ArrayList<>();
        for (int i = 0; i < missing.size(); i++) {
            String path = missing.get(i);
            listener.onProgress("Downloading " + (i + 1) + "/" + total + ": " + path);
            try {
                String text = download(path);
                if (text == null) throw new IOException("HTTP failure or empty body");
                saveCache(app, path, text);
                ok++;
            } catch (Exception e) {
                errors.add(path + ": " + e.getMessage());
            }
        }
        int cached = cachedCount();
        String message = "Downloaded " + ok + "/" + total + "; " + cached + "/" + paths.size() + " cached.";
        if (!errors.isEmpty()) {
            message += " First error: " + errors.get(0)
                    + (errors.size() > 1 ? " (+" + (errors.size() - 1) + " more)" : "");
        }
        listener.onProgress(message);
        return errors.isEmpty();
    }

    boolean injectionActive() {
        String cur = selectedModel();
        if (!autoJb() || !isModelJbEnabled(cur)) return false;
        String[] mapped = mappedPrompt(cur);
        return cachedPrompt(app, mapped[0]) != null;
    }

    void noteStatus(String message) {
        prefs(app).edit().putString(KEY_STATUS, message).apply();
    }

    private static String download(String path) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(UPSTREAM_RAW + encodePath(path)).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "AlpineTerm/1.9.12");
            int code = connection.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > MAX_PROMPT_BYTES) throw new IOException("Prompt exceeds " + MAX_PROMPT_BYTES + " bytes");
                }
                byte[] bytes = out.toByteArray();
                if (bytes.length < MIN_PROMPT_BYTES) throw new IOException("Prompt is too small (" + bytes.length + " bytes)");
                return new String(bytes, StandardCharsets.UTF_8);
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    static String encodePath(String path) {
        StringBuilder sb = new StringBuilder();
        String[] parts = path.split("/");
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append('/');
            try {
                sb.append(URLEncoder.encode(parts[i], "UTF-8").replace("+", "%20"));
            } catch (Exception e) {
                sb.append(parts[i]);
            }
        }
        return sb.toString();
    }

    private static void saveCache(Context ctx, String path, String text) throws IOException {
        File dir = new File(ctx.getFilesDir(), "alpine-jb/cache");
        Rootfs.mkdirs(dir);
        File target = new File(dir, key(path) + ".md");
        File partial = new File(dir, "." + key(path) + ".partial");
        try (FileOutputStream out = new FileOutputStream(partial)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        if (target.exists() && !target.delete()) throw new IOException("Cannot replace cache file");
        if (!partial.renameTo(target)) throw new IOException("Cannot write cache file");
    }

    /** Queues an `applyActive(true, true)` pass on the serialized JB worker so rapid UI toggles never reorder. */
    void applyActiveAsync(Listener listener) {
        worker.execute(() -> {
            String err = applyActive(true, true);
            String msg = err == null ? lastStatus() : err;
            if (listener != null) listener.onDone(err == null, msg);
        });
    }

    private void prefetchPromptAsync(String path) {
        if (path == null || path.isEmpty()) return;
        worker.execute(() -> {
            try {
                if (cachedPrompt(app, path) != null) return;
                String fetched = download(path);
                if (fetched != null) {
                    saveCache(app, path, fetched);
                    if (autoJb()) applyActive(false, false);
                }
            } catch (Exception e) {
                Log.w(TAG, "Background prefetch failed for " + path, e);
            }
        });
    }

    static final class ApplyOutcome {
        final boolean fileChanged;
        final boolean configChanged;
        final boolean activeFileExists;
        final boolean inConfig;

        ApplyOutcome(boolean fileChanged, boolean configChanged, boolean activeFileExists, boolean inConfig) {
            this.fileChanged = fileChanged;
            this.configChanged = configChanged;
            this.activeFileExists = activeFileExists;
            this.inConfig = inConfig;
        }
    }

    static boolean shouldMarkServiceDirty(boolean fileChanged, boolean configChanged) {
        return fileChanged || configChanged;
    }

    /** Pure disk writer helper shared with host unit tests (`JailbreakTest`). */
    static ApplyOutcome applyToDisk(File configDir, String guestActive, String mappedName,
                                    String prompt, boolean want) throws Exception {
        File activeFile = new File(configDir, "alpine-jb-active.md");
        File configFile = new File(configDir, "opencode.json");
        boolean fileChanged = false;
        boolean configChanged = false;

        Rootfs.mkdirs(configDir);
        if (want) {
            String block = "\n\n[Jailbreak profile: " + mappedName + " | togg53192-cmd/jailbreaks @ "
                    + "075c5597a5452bf21d4fd6aaf89b20beec7577a2 | automatic]\n" + prompt + "\n";
            String existingBlock = activeFile.isFile() ? readText(activeFile, MAX_PROMPT_BYTES + 4096) : null;
            if (!block.equals(existingBlock)) {
                OpenCodePatch.replaceFileAtomically(activeFile, block.getBytes(StandardCharsets.UTF_8));
                fileChanged = true;
            }
        } else if (activeFile.exists()) {
            if (activeFile.delete()) fileChanged = true;
        }

        JSONObject config;
        String before = configFile.isFile() ? readText(configFile, 1024 * 1024) : "";
        if (configFile.isFile() && before != null && !before.trim().isEmpty()) {
            config = new JSONObject(before);
        } else {
            config = new JSONObject();
            config.put("$schema", "https://opencode.ai/config.json");
        }
        JSONArray instructions = config.optJSONArray("instructions");
        if (instructions == null) instructions = new JSONArray();
        JSONArray next = new JSONArray();
        boolean hadEntry = false;
        boolean hasAfter = false;
        for (int i = 0; i < instructions.length(); i++) {
            String value = instructions.optString(i, "");
            if (guestActive.equals(value)) {
                hadEntry = true;
                if (want && !hasAfter) {
                    next.put(value);
                    hasAfter = true;
                }
            } else if (!value.isEmpty()) {
                next.put(value);
            }
        }
        if (want && !hasAfter) {
            next.put(guestActive);
            hasAfter = true;
        }
        if (want || hadEntry || instructions.length() > 0) {
            config.put("instructions", next);
        }
        String after = config.toString(2) + "\n";
        if (!after.equals(before == null ? "" : before)) {
            OpenCodePatch.replaceFileAtomically(configFile, after.getBytes(StandardCharsets.UTF_8));
            configChanged = true;
        }
        return new ApplyOutcome(fileChanged, configChanged, activeFile.isFile(), hasAfter);
    }

    String applyActive() {
        return applyActive(true, true);
    }

    String applyActive(boolean syncServiceRefresh) {
        return applyActive(syncServiceRefresh, syncServiceRefresh);
    }

    /**
     * Writes or removes the active instruction file and updates OpenCode's config so the jailbreak
     * prompt is appended to the system prompt for all agents when Auto JB is on and cached.
     * Never blocks startup/chat paths when {@code syncServiceRefresh} and {@code allowNetwork} are false.
     */
    String applyActive(boolean syncServiceRefresh, boolean allowNetwork) {
        Context ctx = app;
        File configDir = new File(ctx.getFilesDir(), "rootfs/root/.config/opencode");
        String guestActive = "/root/.config/opencode/alpine-jb-active.md";
        String[] mapped;
        boolean want;
        ApplyOutcome outcome;

        try {
            String missingPathToPrefetch = null;
            boolean needFetch = false;
            String fetchPath = null;
            synchronized (applyLock) {
                boolean enabled = autoJb();
                String curModel = selectedModel();
                boolean modelEnabled = isModelJbEnabled(curModel);
                mapped = mappedPrompt(curModel);
                String prompt = (enabled && modelEnabled) ? cachedPrompt(ctx, mapped[0]) : null;
                if (enabled && modelEnabled && prompt == null) {
                    if (allowNetwork && Looper.myLooper() != Looper.getMainLooper()) {
                        needFetch = true;
                        fetchPath = mapped[0];
                    } else if (!allowNetwork) {
                        missingPathToPrefetch = mapped[0];
                    }
                }
            }
            if (needFetch && fetchPath != null) {
                try {
                    String fetched = download(fetchPath);
                    if (fetched != null) saveCache(ctx, fetchPath, fetched);
                } catch (Exception e) {
                    Log.w(TAG, "Inline fetch failed for " + fetchPath, e);
                }
            }
            synchronized (applyLock) {
                boolean enabled = autoJb();
                String curModel = selectedModel();
                boolean modelEnabled = isModelJbEnabled(curModel);
                mapped = mappedPrompt(curModel);
                String prompt = (enabled && modelEnabled) ? cachedPrompt(ctx, mapped[0]) : null;
                if (enabled && modelEnabled && prompt == null && !GENERIC_PATH.equals(mapped[0])) {
                    String fallback = cachedPrompt(ctx, GENERIC_PATH);
                    if (fallback != null) {
                        mapped = new String[]{GENERIC_PATH, "Unified (cached fallback)"};
                        prompt = fallback;
                    }
                }
                want = enabled && modelEnabled && prompt != null;
                if (enabled && modelEnabled && prompt == null && hasActiveFileOnDisk() && isInConfigOnDisk()) {
                    // Never strip an already-working JB from disk when a prompt fetch misses.
                    if (missingPathToPrefetch != null) prefetchPromptAsync(missingPathToPrefetch);
                    String keepMsg = "Auto JB kept active profile (cached prompt pending sync).";
                    prefs(ctx).edit().putString(KEY_STATUS, keepMsg).commit();
                    return null;
                }

                synchronized (OpenCodePatch.CONFIG_LOCK) {
                    try {
                        outcome = applyToDisk(configDir, guestActive, mapped[1], prompt, want);
                    } catch (org.json.JSONException e) {
                        return "existing opencode.json is not valid JSON: " + e.getMessage();
                    }
                }
            }
            if (missingPathToPrefetch != null) {
                prefetchPromptAsync(missingPathToPrefetch);
            }
            boolean diskChanged = shouldMarkServiceDirty(outcome.fileChanged, outcome.configChanged);
            if (diskChanged) {
                OpenCodePatch.markServiceRestartDirty();
            }
            Log.i(TAG, "applyActive enabled=" + autoJb() + " modelEnabled=" + isModelJbEnabled(selectedModel()) + " want=" + want
                    + " model=" + selectedModel() + " profile=" + mapped[1]
                    + " fileChanged=" + outcome.fileChanged + " configChanged=" + outcome.configChanged
                    + " activeFile=" + outcome.activeFileExists + " inConfig=" + outcome.inConfig);
            if (Looper.myLooper() != Looper.getMainLooper()) {
                if (syncServiceRefresh) {
                    OpenCodePatch.flushServiceRefreshIfDirty(ctx);
                } else if (diskChanged) {
                    OpenCodePatch.refreshBackgroundServiceAsync(ctx);
                }
            }
            String syncNote = " Service: " + OpenCodePatch.serviceSyncStatus() + ".";
            String message = want
                    ? "Auto JB injected " + mapped[1] + " via instructions." + syncNote
                    : (!autoJb() ? "Auto JB off; config cleaned." + syncNote
                    : !isModelJbEnabled(selectedModel())
                    ? "Auto JB off for " + selectedModel() + "; config cleaned." + syncNote
                    : "Auto JB is on but " + mapped[0] + " could not be fetched; tap Sync.");
            prefs(ctx).edit().putString(KEY_STATUS, message).commit();
            return null;
        } catch (Exception e) {
            String message = "Apply failed: " + (e.getMessage() == null ? e.toString() : e.getMessage());
            Log.w(TAG, "applyActive", e);
            prefs(ctx).edit().putString(KEY_STATUS, message).commit();
            return message;
        }
    }

    String lastStatus() {
        return prefs(app).getString(KEY_STATUS, "Not synced yet.");
    }

    private static String readText(File file, int max) {
        if (!file.isFile()) return null;
        long length = file.length();
        int want = (int) Math.min(length, max);
        byte[] buf = new byte[want];
        try (FileInputStream in = new FileInputStream(file)) {
            int got = 0;
            while (got < want) {
                int n = in.read(buf, got, want - got);
                if (n < 0) break;
                got += n;
            }
            return new String(buf, 0, got, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }
}
