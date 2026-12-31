package dev.aiwolfie.alpineterm;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import org.json.JSONObject;

/** Proxy-pool egress rotation and free-usage probing for the guest OpenCode server. */
final class EgressManager {
    static final String PREFS = OpenCodePatch.PREFS;
    static final String KEY_POOL = "proxy_pool";
    static final String KEY_ACTIVE = "active_proxy";
    static final String KEY_ACTIVE_URL = "active_proxy_url";
    static final String KEY_AUTO_EGRESS = "auto_egress";
    enum Route {
        DIRECT("Direct"), POOL("Proxy pool"), WARP("WARP");
        final String label;
        Route(String label) { this.label = label; }
        static Route saved(int index, boolean warp) {
            return index >= 0 ? POOL : warp ? WARP : DIRECT;
        }
    }

    Route route() { return Route.saved(activeIndex(), warpActive()); }

    String routeBadge() {
        Route selected = route();
        if (selected == Route.DIRECT) return "Direct";
        EgressProxy.Upstream upstream = proxy.getUpstream();
        if (upstream == null || (selected == Route.WARP && WarpTunnel.get().activePort() <= 0))
            return "Offline";
        if (selected == Route.WARP) return "WARP";
        return upstream.socks ? "SOCKS5" : upstream.tls ? "HTTPS" : "HTTP";
    }

    static final String KEY_WARP_ACTIVE = "warp_active";
    static final String KEY_LAST_STATUS = "egress_last_status";

    private static final String TAG = "AlpineEgress";
    private static final String SESSION_PLACEHOLDER = "{session}";
    private static final int MAX_TEMPLATE_CANDIDATES = 8;
    private static final int CONNECT_CHECK_TIMEOUT_MS = 2500;
    private static final String PROBE_MODEL = "opencode/deepseek-v4.1-flash-free";
    private static final String PROBE_PROMPT = "Reply with exactly WC_OK and nothing else.";
    private static final long PROBE_TIMEOUT_SECONDS = 20;
    private static final Pattern WC_OK = Pattern.compile("(?m)^\\s*WC_OK\\s*$");
    private static final Pattern ANSI = Pattern.compile(
            "\u001B\\[[\\x30-\\x3F]*[\\x20-\\x2F]*[\\x40-\\x7E]"
            + "|\u001B\\][^\u0007\u001B]*(?:\u0007|\u001B\\\\)"
            + "|\r");

    private static final String IP_BLOCK_GUIDANCE = "The provider refused this exit with an IP-reputation block. "
            + "Try another exit.";
    private static final String NON_IP_GUIDANCE = "The provider refused free usage for a non-IP reason "
            + "(client/region/eligibility); rotating exits will not fix it.";
    private static final String UNVERIFIED_GUIDANCE = "Could not verify free usage with the installed OpenCode CLI. "
            + "Check that OpenCode works and that the route reaches opencode.ai.";

    enum Usage {
        WORKS("free usage works"),
        QUOTA("free-usage quota exhausted"),
        IP_BLOCKED("IP reputation block"),
        NON_IP("non-IP free-tier refusal"),
        UNVERIFIED("unverified");

        final String label;

        Usage(String label) { this.label = label; }
    }

    interface Listener {
        void onProgress(String message);
        void onDone(boolean ok, String message);
    }

    static final class RotateResult {
        final boolean ok;
        final String message;

        RotateResult(boolean ok, String message) {
            this.ok = ok;
            this.message = message == null ? "" : message;
        }
    }

    private static final class Candidate {
        final int index;
        final String rawUrl;
        final EgressProxy.Upstream spec;
        final String label;

        Candidate(int index, String rawUrl, EgressProxy.Upstream spec, String label) {
            this.index = index;
            this.rawUrl = rawUrl;
            this.spec = spec;
            this.label = label;
        }
    }

    private static final class ProbeRun {
        final int exitCode;
        final String output;

        ProbeRun(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output == null ? "" : output;
        }
    }

    private static final class ProbeResult {
        final Usage usage;
        final String detail;

        ProbeResult(Usage usage, String detail) {
            this.usage = usage;
            this.detail = detail == null ? "" : detail;
        }
    }

    private static EgressManager instance;

    private final Context app;
    private final EgressProxy proxy = new EgressProxy();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "alpine-egress-worker");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final Object rotateLock = new Object();
    private volatile boolean lastRotateOk;
    private volatile String lastRotateMessage = "";
    private volatile long lastRotateCompletedAt;
    private final AtomicInteger sessionSeq = new AtomicInteger(0);
    private volatile boolean watcherStarted;
    private volatile String standaloneCheckedBinary;
    private volatile boolean standaloneSupported;
    private int probeCounter;

    private EgressManager(Context context) {
        this.app = context.getApplicationContext();
        proxy.requireUpstream(route() != Route.DIRECT);
    }

    static synchronized EgressManager get(Context context) {
        if (instance == null) instance = new EgressManager(context);
        return instance;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean hasProfile(Context context) {
        return new File(context.getFilesDir(), "rootfs/etc/profile.d/91-alpine-opencode-patch.sh").isFile();
    }

    /**
     * Environment entries that point the guest at the loopback gateway. The gateway is always
     * active so swapping the upstream exit changes egress without relaunching the server.
     */
    static List<String> proxyEnv(Context context) {
        List<String> result = new ArrayList<>();
        try {
            EgressManager manager = get(context);
            manager.ensureProxy();
            String url = manager.gatewayUrl();
            result.add("HTTP_PROXY=" + url);
            result.add("HTTPS_PROXY=" + url);
            result.add("http_proxy=" + url);
            result.add("https_proxy=" + url);
            result.add("NO_PROXY=127.0.0.1,localhost,::1");
            result.add("no_proxy=127.0.0.1,localhost,::1");
        } catch (Exception e) {
            Log.w(TAG, "proxyEnv", e);
        }
        return result;
    }

    synchronized void ensureProxy() throws IOException {
        proxy.start();
    }

    String gatewayUrl() throws IOException {
        ensureProxy();
        int port = proxy.port();
        if (port <= 0) throw new IOException("Egress gateway is not listening");
        return "http://127.0.0.1:" + port;
    }

    synchronized void prepare() {
        try {
            ensureProxy();
        } catch (IOException e) {
            Log.w(TAG, "Could not start egress gateway", e);
            return;
        }
        EgressProxy.Upstream active = null;
        String line = activePoolLine(app);
        if (line != null) {
            try {
                active = EgressProxy.parse(line);
                setWarpActive(false);
                WarpTunnel.get().stop();
            } catch (IOException e) {
                Log.w(TAG, "Active proxy is invalid: " + e.getMessage());
            }
        } else if (warpActive() && WarpTunnel.isSupported(app)) {
            int wp = WarpTunnel.get().activePort();
            if (wp > 0) {
                active = new EgressProxy.Upstream(true, false, "127.0.0.1", wp, null, null);
            } else if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
                try {
                    active = WarpTunnel.get().start(app, false);
                } catch (IOException e) {
                    Log.w(TAG, "WARP resume failed: " + e.getMessage());
                }
            } else {
                worker.execute(this::prepare);
            }
        }
        proxy.setUpstream(active);
    }

    /** Installs the login profile hook so shells route opencode through the app gateway. */
    void writeProfile(Context context) {
        try {
            String url = gatewayUrl();
            File dir = new File(context.getFilesDir(), "rootfs/etc/profile.d");
            Rootfs.mkdirs(dir);
            File profile = new File(dir, "91-alpine-opencode-patch.sh");
            String content = "# Alpine Terminal OpenCode patch: route provider traffic through the app gateway\n"
                    + "export HTTP_PROXY=" + url + "\n"
                    + "export HTTPS_PROXY=" + url + "\n"
                    + "export http_proxy=" + url + "\n"
                    + "export https_proxy=" + url + "\n"
                    + "export NO_PROXY=127.0.0.1,localhost,::1\n"
                    + "export no_proxy=127.0.0.1,localhost,::1\n";
            if (profile.isFile() && content.equals(readText(profile, 4096))) return;
            File partial = new File(dir, ".91-alpine-opencode-patch.partial");
            try (FileOutputStream out = new FileOutputStream(partial)) {
                out.write(content.getBytes(StandardCharsets.UTF_8));
            }
            if (profile.exists() && !profile.delete()) throw new IOException("Cannot replace egress profile");
            if (!partial.renameTo(profile)) throw new IOException("Cannot write egress profile");
        } catch (Exception e) {
            Log.w(TAG, "writeProfile", e);
        }
    }

    private static File latestOpenCodeLog(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "rootfs/root/.local/share/opencode/log");
        if (!dir.isDirectory()) return null;
        File[] files = dir.listFiles((d, name) -> name.endsWith(".log"));
        if (files == null || files.length == 0) {
            File fallback = new File(dir, "opencode.log");
            return fallback.isFile() ? fallback : null;
        }
        File newest = null;
        long bestMod = -1;
        for (File f : files) {
            if (!f.isFile()) continue;
            long mod = f.lastModified();
            if (newest == null || mod > bestMod || (mod == bestMod && f.getName().compareTo(newest.getName()) > 0)) {
                newest = f;
                bestMod = mod;
            }
        }
        return newest;
    }

    /** Watches the CLI log for free-tier limit markers and rotates exits automatically. */
    void startWatcher(Context context) {
        if (watcherStarted) return;
        synchronized (this) {
            if (watcherStarted) return;
            watcherStarted = true;
        }
        final Context ctx = context.getApplicationContext();
        Thread thread = new Thread(() -> {
            String lastPath = "";
            long lastOffset = -1;
            long lastRotate = 0;
            while (true) {
                try {
                    Thread.sleep(4000);
                } catch (InterruptedException e) {
                    return;
                }
                try {
                    JailbreakManager.get(ctx).syncModelFromTuiIfChanged();
                    if (!canAutoRotate()) {
                        lastOffset = -1;
                        continue;
                    }
                    File log = latestOpenCodeLog(ctx);
                    if (log == null || !log.isFile()) continue;
                    String path = log.getAbsolutePath();
                    long length = log.length();
                    if (!path.equals(lastPath)) {
                        lastPath = path;
                        lastOffset = length;
                        continue;
                    }
                    if (lastOffset < 0 || lastOffset > length) {
                        lastOffset = length;
                        continue;
                    }
                    if (length == lastOffset) continue;
                    int want = (int) Math.min(length - lastOffset, 512 * 1024);
                    byte[] buf = new byte[want];
                    try (RandomAccessFile raf = new RandomAccessFile(log, "r")) {
                        raf.seek(length - want);
                        raf.readFully(buf);
                    }
                    lastOffset = length;
                    String chunk = new String(buf, StandardCharsets.UTF_8);
                    if (!isQuotaText(chunk)) continue;
                    long now = System.currentTimeMillis();
                    if (now - Math.max(lastRotate, lastRotateCompletedAt) < 15_000L) continue;
                    lastRotate = now;
                    rotate(ctx, false, new Listener() {
                        @Override public void onProgress(String message) {
                            Log.i(TAG, "Auto egress: " + message);
                        }
                        @Override public void onDone(boolean ok, String message) {
                            Log.i(TAG, "Auto egress done: " + message);
                        }
                    });
                } catch (Exception e) {
                    Log.w(TAG, "Egress watcher", e);
                }
            }
        }, "alpine-opencode-egress-watch");
        thread.setDaemon(true);
        thread.start();
    }

    static List<String> poolLines(Context context) {
        String raw = prefs(context).getString(KEY_POOL, "");
        List<String> lines = new ArrayList<>();
        for (String part : raw.split("\\r?\\n")) {
            String line = part.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            lines.add(line);
        }
        return lines;
    }

    boolean hasAlternates() {
        List<String> lines = poolLines(app);
        if (lines.size() > 1) return true;
        for (String line : lines) {
            if (line.contains(SESSION_PLACEHOLDER)) return true;
        }
        return false;
    }

    int activeIndex() {
        int index = prefs(app).getInt(KEY_ACTIVE, -1);
        int count = poolLines(app).size();
        if (index < 0 || index >= count) return -1;
        return index;
    }

    private void setActive(int index, String rawUrl) {
        SharedPreferences.Editor editor = prefs(app).edit().putInt(KEY_ACTIVE, index);
        if (rawUrl == null || rawUrl.isEmpty()) editor.remove(KEY_ACTIVE_URL);
        else editor.putString(KEY_ACTIVE_URL, rawUrl);
        editor.commit();
    }

    private String newSessionToken() {
        long timePart = System.nanoTime() & 0xffffffL;
        int seq = sessionSeq.incrementAndGet() & 0xfff;
        return String.format(Locale.ROOT, "alpine-%x-%x", timePart, seq);
    }

    static String resolveTemplate(String entry, String token) {
        return entry.contains(SESSION_PLACEHOLDER) ? entry.replace(SESSION_PLACEHOLDER, token) : entry;
    }

    static boolean acceptsCandidate(List<String> entries, String active) {
        if (active == null || active.trim().isEmpty()) return false;
        String candidate = active.trim();
        for (String entry : entries) {
            if (matchesEntry(entry, candidate)) return true;
            String socksVariant = EgressProxy.toSocks5Url(entry);
            if (!socksVariant.equals(entry) && matchesEntry(socksVariant, candidate)) return true;
        }
        return false;
    }

    private static boolean matchesEntry(String entry, String candidate) {
        if (!entry.contains(SESSION_PLACEHOLDER)) {
            return entry.equals(candidate);
        }
        try {
            EgressProxy.parse(candidate);
        } catch (IOException e) {
            return false;
        }
        int first = entry.indexOf(SESSION_PLACEHOLDER);
        int last = entry.lastIndexOf(SESSION_PLACEHOLDER);
        String prefix = entry.substring(0, first);
        String suffix = entry.substring(last + SESSION_PLACEHOLDER.length());
        if (!candidate.startsWith(prefix) || !candidate.endsWith(suffix)) return false;
        if (candidate.length() < prefix.length() + suffix.length()) return false;
        String middle = candidate.substring(prefix.length(), candidate.length() - suffix.length());
        if (first == last) {
            return !middle.isEmpty() && middle.indexOf('/') < 0 && middle.indexOf('@') < 0
                    && middle.indexOf(' ') < 0;
        }
        String between = entry.substring(first + SESSION_PLACEHOLDER.length(), last);
        int pos = between.isEmpty() ? -1 : middle.indexOf(between);
        if (pos > 0) {
            String token = middle.substring(0, pos);
            return !token.isEmpty() && entry.replace(SESSION_PLACEHOLDER, token).equals(candidate);
        }
        return false;
    }

    private String activePoolLine(Context context) {
        List<String> lines = poolLines(context);
        if (activeIndex() < 0) return null;
        String saved = prefs(context).getString(KEY_ACTIVE_URL, "");
        if (!saved.isEmpty() && acceptsCandidate(lines, saved)) return saved;
        int index = activeIndex();
        if (index < 0 || index >= lines.size()) return null;
        String raw = lines.get(index);
        if (raw.contains(SESSION_PLACEHOLDER)) {
            String resolved = resolveTemplate(raw, newSessionToken());
            setActive(index, resolved);
            return resolved;
        }
        return raw;
    }

    private static String label(int index, EgressProxy.Upstream spec) {
        if (spec == null) return "Direct";
        String scheme = spec.socks ? "socks5://" : (spec.tls ? "https://" : "http://");
        String auth = "";
        return "#" + (index + 1) + " " + scheme + auth + spec.host + ":" + spec.port;
    }

    String activeStatus() {
        int index = activeIndex();
        List<String> lines = poolLines(app);
        if (index < 0 && warpActive()) {
            int wp = WarpTunnel.get().activePort();
            String exitLabel = WarpTunnel.lastExitLabel(app);
            String detail = exitLabel.isEmpty()
                    ? (wp > 0 ? " (127.0.0.1:" + wp + ")" : " (standby)")
                    : (" " + exitLabel + (wp > 0 ? " · 127.0.0.1:" + wp : " · standby"));
            return "Exit: Cloudflare WARP" + detail
                    + " · pool " + lines.size() + " prox" + (lines.size() == 1 ? "y" : "ies");
        }
        if (index < 0) {
            return "Exit: direct · pool " + lines.size() + " prox" + (lines.size() == 1 ? "y" : "ies");
        }
        String line = activePoolLine(app);
        if (line == null) {
            return "Exit #" + (index + 1) + " · invalid proxy";
        }
        try {
            EgressProxy.Upstream spec = EgressProxy.parse(line);
            String scheme = spec.socks ? "socks5://" : (spec.tls ? "https://" : "http://");
            String auth = "";
            return "Exit #" + (index + 1) + " · " + scheme
                    + auth + spec.host + ":" + spec.port + " · pool " + lines.size();
        } catch (IOException e) {
            return "Exit #" + (index + 1) + " · invalid proxy";
        }
    }

    String poolText() {
        return prefs(app).getString(KEY_POOL, "");
    }

    boolean autoEgress() {
        return prefs(app).getBoolean(KEY_AUTO_EGRESS, true);
    }

    void setAutoEgress(boolean enabled) {
        prefs(app).edit().putBoolean(KEY_AUTO_EGRESS, enabled).apply();
    }

    boolean canAutoRotate() {
        return autoEgress() && route() != Route.DIRECT;
    }

    boolean warpActive() {
        return prefs(app).getBoolean(KEY_WARP_ACTIVE, false);
    }

    private void setWarpActive(boolean active) {
        prefs(app).edit().putBoolean(KEY_WARP_ACTIVE, active).commit();
    }

    String savePool(String text) {
        if (!busy.compareAndSet(false,true)) return "Wait for the connection check to finish.";
        try { return savePoolLocked(text); }
        finally {
            synchronized (rotateLock) { busy.set(false); rotateLock.notifyAll(); }
        }
    }

    private String savePoolLocked(String text) {
        List<String> lines = new ArrayList<>();
        if (text != null) {
            for (String part : text.split("\\r?\\n")) {
                String line = part.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                lines.add(line);
            }
        }
        StringBuilder errors = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            try {
                EgressProxy.parse(resolveTemplate(lines.get(i), "alpine-session-probe"));
            } catch (IOException e) {
                errors.append("Line ").append(i + 1).append(": ").append(e.getMessage()).append("\n");
            }
        }
        if (errors.length() > 0) return "Not saved. " + errors.toString().trim();
        SharedPreferences.Editor editor = prefs(app).edit().putString(KEY_POOL, text == null ? "" : text);
        int active = prefs(app).getInt(KEY_ACTIVE, -1);
        if (active >= 0) {
            String current = activePoolLine(app);
            int next = -1;
            for (int i=0; i<lines.size(); i++) {
                if (acceptsCandidate(java.util.Collections.singletonList(lines.get(i)),current)) { next=i; break; }
            }
            if (next < 0) return "Switch to Direct or WARP before removing the active proxy.";
            editor.putInt(KEY_ACTIVE,next);
        }
        editor.commit();
        prepare();
        if (OpenCodePatch.isApplied(app) || !lines.isEmpty() || hasProfile(app)) writeProfile(app);
        saveStatus("Proxy pool saved.");
        return "Saved " + lines.size() + " proxy line" + (lines.size() == 1 ? "" : "s") + ". " + activeStatus();
    }

    String lastStatus() {
        return prefs(app).getString(KEY_LAST_STATUS, "Idle");
    }

    private void saveStatus(String text) {
        prefs(app).edit().putString(KEY_LAST_STATUS, text).apply();
    }

    void rotate(Context context, boolean reset, Listener listener) {
        connect(context,route(),reset,listener);
    }

    void connect(Context context, Route target, boolean reset, Listener listener) {
        if (!busy.compareAndSet(false, true)) {
            listener.onDone(false, "An egress action is already running.");
            return;
        }
        Context ctx = context.getApplicationContext();
        worker.execute(() -> runRotateLocked(ctx, reset, listener,target));
    }

    /**
     * Synchronously rotates to a working exit (or joins an in-flight rotation if one is already
     * running) so in-progress chat turns can retry cleanly on the new exit.
     */
    RotateResult rotateBlocking(Context context, boolean reset, Listener progress) {
        Context ctx = context.getApplicationContext();
        if (busy.compareAndSet(false, true)) {
            final RotateResult[] box = new RotateResult[1];
            runRotateLocked(ctx, reset, new Listener() {
                @Override public void onProgress(String message) {
                    if (progress != null) progress.onProgress(message);
                }
                @Override public void onDone(boolean ok, String message) {
                    box[0] = new RotateResult(ok, message);
                }
            });
            return box[0] != null ? box[0] : new RotateResult(lastRotateOk, lastRotateMessage);
        }
        synchronized (rotateLock) {
            long deadline = System.currentTimeMillis() + 120_000L;
            while (busy.get()) {
                long rem = deadline - System.currentTimeMillis();
                if (rem <= 0) return new RotateResult(false, "Timed out waiting for egress rotation.");
                try { rotateLock.wait(Math.min(rem, 1000L)); }
                catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return new RotateResult(false, "Interrupted while rotating exit.");
                }
            }
            if (lastRotateOk && System.currentTimeMillis() - lastRotateCompletedAt <= 25_000L) {
                try { clearSessionFreeLimits(ctx); } catch (Exception ignored) {}
                return new RotateResult(true, lastRotateMessage);
            }
        }
        // Previous rotation failed or was stale; try once more cleanly.
        if (busy.compareAndSet(false, true)) {
            final RotateResult[] box = new RotateResult[1];
            runRotateLocked(ctx, reset, new Listener() {
                @Override public void onProgress(String message) {
                    if (progress != null) progress.onProgress(message);
                }
                @Override public void onDone(boolean ok, String message) {
                    box[0] = new RotateResult(ok, message);
                }
            });
            return box[0] != null ? box[0] : new RotateResult(lastRotateOk, lastRotateMessage);
        }
        return new RotateResult(false, lastRotateMessage.isEmpty() ? "An egress action is already running." : lastRotateMessage);
    }

    private void runRotateLocked(Context ctx, boolean reset, Listener listener) {
        runRotateLocked(ctx,reset,listener,route());
    }

    private void runRotateLocked(Context ctx, boolean reset, Listener listener, Route target) {
        final boolean[] outcome = {false};
        final String[] outMsg = {""};
        try {
            doRotate(ctx, target, reset, new Listener() {
                @Override public void onProgress(String message) {
                    listener.onProgress(message);
                }
                @Override public void onDone(boolean ok, String message) {
                    outcome[0] = ok;
                    outMsg[0] = message == null ? "" : message;
                    listener.onDone(ok, message);
                }
            });
        } catch (Exception e) {
            String message = "Egress action failed: " + (e.getMessage() == null ? e.toString() : e.getMessage());
            outcome[0] = false;
            outMsg[0] = message;
            saveStatus(message);
            listener.onDone(false, message);
            try { prepare(); } catch (Exception ignored) {}
        } finally {
            synchronized (rotateLock) {
                lastRotateOk = outcome[0];
                lastRotateMessage = outMsg[0];
                lastRotateCompletedAt = System.currentTimeMillis();
                busy.set(false);
                rotateLock.notifyAll();
            }
        }
    }

    private List<Candidate> buildCandidates(Context ctx, boolean reset, Listener listener) {
        List<String> lines = poolLines(ctx);
        int count = lines.size();
        int active = activeIndex();
        List<Candidate> result = new ArrayList<>();
        if (count == 0) {

            return result;
        }
        String currentUrl = active >= 0 ? activePoolLine(ctx) : null;
        if (reset && active >= 0 && currentUrl != null) {
            try {
                EgressProxy.Upstream spec = EgressProxy.parse(currentUrl);
                result.add(new Candidate(active, currentUrl, spec, label(active, spec)));
            } catch (IOException e) {
                listener.onProgress("Skipping active exit #" + (active + 1) + ": " + e.getMessage());
            }
        }
        int start = active >= 0 ? (active + 1) % count : 0;
        for (int offset = 0; offset < count; offset++) {
            int idx = (start + offset) % count;
            String raw = lines.get(idx);
            if (raw.contains(SESSION_PLACEHOLDER)) {
                for (int n = 0; n < MAX_TEMPLATE_CANDIDATES && result.size() < MAX_TEMPLATE_CANDIDATES + 1; n++) {
                    String resolved = resolveTemplate(raw, newSessionToken());
                    if (resolved.equals(currentUrl)) continue;
                    try {
                        EgressProxy.Upstream spec = EgressProxy.parse(resolved);
                        result.add(new Candidate(idx, resolved, spec, label(idx, spec)));
                    } catch (IOException e) {
                        listener.onProgress("Skipping exit #" + (idx + 1) + ": " + e.getMessage());
                        break;
                    }
                }
            } else {
                if (raw.equals(currentUrl) && reset) continue;
                try {
                    EgressProxy.Upstream spec = EgressProxy.parse(raw);
                    result.add(new Candidate(idx, raw, spec, label(idx, spec)));
                } catch (IOException e) {
                    listener.onProgress("Skipping exit #" + (idx + 1) + ": " + e.getMessage());
                }
            }
        }
        return result;
    }

    private synchronized void useDirect() {
        setActive(-1,null);
        setWarpActive(false);
        proxy.setUpstream(null);
        proxy.requireUpstream(false);
        proxy.drainOld(0);
        WarpTunnel.get().stop();
    }

    private void doRotate(Context ctx, Route target, boolean reset, Listener listener) throws Exception {
        ensureProxy();
        if (target == Route.DIRECT) {
            useDirect();
            saveStatus("Using your device’s internet connection.");
            listener.onDone(true,lastStatus());
            return;
        }
        boolean canWarp = target == Route.WARP;
        if (canWarp && !WarpTunnel.isSupported(ctx)) {
            saveStatus("WARP is unavailable on this device.");
            listener.onDone(false,lastStatus());
            return;
        }
        List<Candidate> candidates = target == Route.POOL ? buildCandidates(ctx,reset,listener)
                : java.util.Collections.emptyList();
        if (candidates.isEmpty() && !canWarp) {
            String message = "No valid proxy exits available. Check your pool entries and save again.";
            saveStatus(message);
            listener.onDone(false, message);
            return;
        }

        EgressProxy probeProxy = new EgressProxy();
        probeProxy.startEphemeral();
        String lastLabel = "";
        String lastError = "";
        boolean sawNonIp = false;
        boolean anyQuota = false;
        boolean anyIpBlocked = false;
        try {
            for (Candidate candidate : candidates) {
                EgressProxy.Upstream activeSpec = candidate.spec;
                String activeUrl = candidate.rawUrl;
                String activeLabel = candidate.label;
                lastLabel = activeLabel;
                listener.onProgress("Checking reachability on " + activeLabel + "…");
                try {
                    EgressProxy.testConnect("opencode.ai", 443, activeSpec, CONNECT_CHECK_TIMEOUT_MS);
                } catch (IOException e) {
                    if (!activeSpec.socks && !activeSpec.tls) {
                        EgressProxy.Upstream socksSpec = EgressProxy.asSocks5(activeSpec);
                        String socksLabel = label(candidate.index, socksSpec);
                        listener.onProgress("HTTP failed on " + activeLabel + "; trying " + socksLabel + "…");
                        try {
                            EgressProxy.testConnect("opencode.ai", 443, socksSpec, CONNECT_CHECK_TIMEOUT_MS);
                            activeSpec = socksSpec;
                            activeUrl = EgressProxy.toSocks5Url(candidate.rawUrl);
                            activeLabel = socksLabel;
                            lastLabel = activeLabel;
                        } catch (IOException socksErr) {
                            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                            String smsg = socksErr.getMessage() == null ? socksErr.toString() : socksErr.getMessage();
                            lastError = msg + " / SOCKS5: " + smsg;
                            listener.onProgress("Skipping " + activeLabel + ": " + lastError);
                            continue;
                        }
                    } else {
                        lastError = e.getMessage() == null ? e.toString() : e.getMessage();
                        listener.onProgress("Skipping " + activeLabel + ": " + lastError);
                        continue;
                    }
                }
                if (!reset) {
                    finishWorkingExit(ctx, candidate.index, activeUrl, activeSpec, activeLabel, false, true, listener);
                    return;
                }
                probeProxy.setUpstream(activeSpec);
                listener.onProgress("Probing " + activeLabel + " (free usage)…");
                ProbeResult result = probe(ctx, probeProxy.port(), listener);
                listener.onProgress(activeLabel + ": " + result.usage.label);
                if (result.usage == Usage.WORKS) {
                    finishWorkingExit(ctx, candidate.index, activeUrl, activeSpec, activeLabel, reset, false, listener);
                    return;
                }
                if (result.usage == Usage.NON_IP) {
                    sawNonIp = true;
                    break;
                }
                if (result.usage == Usage.QUOTA) anyQuota = true;
                else if (result.usage == Usage.IP_BLOCKED) anyIpBlocked = true;
                if (!result.detail.isEmpty()) lastError = result.detail;
            }

            if (!sawNonIp && canWarp) {
                Set<String> seenWarpIps = new HashSet<>();
                String prevWarpIp = warpActive() ? WarpTunnel.lastExitIp(ctx) : "";
                if (!prevWarpIp.isEmpty()) seenWarpIps.add(prevWarpIp);

                for (int attempt = 1; attempt <= 4; attempt++) {
                    if (attempt > 1) {
                        try { Thread.sleep(200L); }
                        catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                    boolean freshReg = (attempt == 2 || attempt == 4);
                    String warpLabel = "Cloudflare WARP #" + attempt;
                    lastLabel = warpLabel;
                    listener.onProgress("Rotating " + warpLabel + "…");
                    EgressProxy.Upstream warpSpec;
                    try {
                        warpSpec = WarpTunnel.get().start(ctx, freshReg, true);
                    } catch (IOException e) {
                        lastError = e.getMessage() == null ? e.toString() : e.getMessage();
                        listener.onProgress(warpLabel + " failed: " + lastError);
                        if (!freshReg) continue;
                        break;
                    }
                    try {
                        EgressProxy.testConnect("opencode.ai", 443, warpSpec, CONNECT_CHECK_TIMEOUT_MS);
                    } catch (IOException e) {
                        lastError = e.getMessage() == null ? e.toString() : e.getMessage();
                        listener.onProgress("Skipping " + warpLabel + ": " + lastError);
                        continue;
                    }
                    String[] trace = WarpTunnel.probeTrace(warpSpec);
                    if (trace == null) {
                        lastError = "Cloudflare did not confirm an active WARP connection.";
                        listener.onProgress(lastError);
                        continue;
                    }
                    String exitIp = trace[0];
                    String exitColo = trace[1];
                    if (!exitIp.isEmpty()) {
                        warpLabel = "Cloudflare WARP (" + exitIp + (exitColo.isEmpty() ? "" : " · " + exitColo) + ")";
                        lastLabel = warpLabel;
                    }
                    if (!reset) {
                        if (!exitIp.isEmpty() && seenWarpIps.contains(exitIp) && attempt < 4) {
                            listener.onProgress("Same WARP IP " + exitIp + "; trying next endpoint…");
                            continue;
                        }
                        if (!exitIp.isEmpty()) WarpTunnel.saveTrace(ctx, exitIp, exitColo);
                        finishWorkingExit(ctx, -1, null, warpSpec, warpLabel, false, true, listener);
                        return;
                    }
                    if (!exitIp.isEmpty() && seenWarpIps.contains(exitIp) && attempt < 4) {
                        listener.onProgress("Skipping already-tried WARP IP " + exitIp + "…");
                        continue;
                    }
                    if (!exitIp.isEmpty()) seenWarpIps.add(exitIp);
                    probeProxy.setUpstream(warpSpec);
                    listener.onProgress("Probing " + warpLabel + " (free usage)…");
                    ProbeResult result = probe(ctx, probeProxy.port(), listener);
                    listener.onProgress(warpLabel + ": " + result.usage.label);
                    if (result.usage == Usage.WORKS) {
                        if (!exitIp.isEmpty()) WarpTunnel.saveTrace(ctx, exitIp, exitColo);
                        finishWorkingExit(ctx, -1, null, warpSpec, warpLabel, reset, false, listener);
                        return;
                    }
                    if (result.usage == Usage.NON_IP) {
                        sawNonIp = true;
                        break;
                    }
                    if (result.usage == Usage.QUOTA) anyQuota = true;
                    else if (result.usage == Usage.IP_BLOCKED) anyIpBlocked = true;
                    if (!result.detail.isEmpty()) lastError = result.detail;
                }
                WarpTunnel.get().stop();
                if (route() == Route.WARP) proxy.setUpstream(null);
            }
        } finally {
            probeProxy.stop();
        }

        String where = lastLabel.isEmpty() ? "" : " (last exit: " + lastLabel + ")";
        String message;
        if (sawNonIp) {
            message = NON_IP_GUIDANCE;
        } else if (anyQuota) {
            message = ReplyState.LIMIT_MESSAGE;
        } else if (anyIpBlocked) {
            message = "No working exit found" + where + ". " + IP_BLOCK_GUIDANCE;
        } else {
            message = (reset ? "Could not verify free usage" + where + ". " + UNVERIFIED_GUIDANCE : "Could not connect to " + target.label + ".")
                    + (lastError.isEmpty() ? "" : " Detail: " + lastError);
        }
        saveStatus(message);
        listener.onDone(false, message);
    }

    private synchronized void finishWorkingExit(Context ctx, int index, String rawUrl, EgressProxy.Upstream spec,
                                   String label, boolean reset, boolean fastSwitch, Listener listener) {
        proxy.requireUpstream(true);
        setActive(index, rawUrl);
        setWarpActive(index < 0);
        if (index >= 0) WarpTunnel.get().stop();
        proxy.setUpstream(spec);
        proxy.drainOld(150);
        String cleared = "";
        boolean sessionCleared = reset && clearSessionFreeLimits(ctx);
        if (reset) {
            try {
                boolean authCleared = clearFreeSignIn(ctx);
                if (authCleared || sessionCleared) {
                    cleared = " Saved free sign-in and session holds cleared.";
                }
            } catch (Exception e) {
                cleared = " Could not clear saved sign-in: " + e.getMessage();
            }
        } else if (sessionCleared) {
            cleared = " Session free-limit holds cleared.";
        }
        if (!fastSwitch) refreshBackgroundServiceIfRunning(ctx);
        String verb = reset ? "Free usage works on " : "Connected to ";
        String message = verb + label + "." + cleared;
        saveStatus(message);
        writeProfile(ctx);
        listener.onDone(true, message);
    }

    private ProbeResult probe(Context ctx, int probeGatewayPort, Listener listener) {
        Usage last = Usage.UNVERIFIED;
        String lastDetail = "";
        int unverified = 0;
        for (int attempt = 0; attempt < 2; attempt++) {
            ProbeRun run = runProbeOnce(ctx, probeGatewayPort, attempt, true);
            String combined = run.output == null ? "" : run.output;
            String lower = combined.toLowerCase(Locale.ROOT);
            if (lower.contains("modelnotfound") || lower.contains("model not found")) {
                run = runProbeOnce(ctx, probeGatewayPort, attempt, false);
            }
            Usage verdict = classify(run.exitCode, run.output);
            last = verdict;
            String summary = summarizeOutput(run.output, run.exitCode);
            if (!summary.isEmpty()) lastDetail = summary;
            if (verdict == Usage.WORKS) return new ProbeResult(Usage.WORKS, "");
            if (verdict == Usage.QUOTA || verdict == Usage.IP_BLOCKED || verdict == Usage.NON_IP) {
                return new ProbeResult(verdict, lastDetail);
            }
            unverified++;
        }
        return new ProbeResult(unverified > 0 ? Usage.UNVERIFIED : last, lastDetail);
    }

    private boolean supportsStandalone(Context ctx, String binary) {
        if (binary.equals(standaloneCheckedBinary)) return standaloneSupported;
        boolean supported = false;
        File out = new File(ctx.getFilesDir(), "tmp/opencode-run-help.txt");
        Process process = null;
        try {
            Rootfs.mkdirs(out.getParentFile());
            List<String> cmd = OpenCodePatch.prootPrefix(ctx);
            cmd.addAll(Arrays.asList(
                    "/usr/bin/env", "-i",
                    "HOME=/root",
                    "PATH=/root/.opencode/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                    "LANG=C.UTF-8",
                    "TMPDIR=/tmp",
                    "TERM=dumb",
                    binary, "run", "--help"));
            ProcessBuilder pb = OpenCodePatch.guestBuilder(ctx, cmd);
            pb.redirectErrorStream(true);
            pb.redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")));
            pb.redirectOutput(ProcessBuilder.Redirect.to(out));
            process = pb.start();
            try { process.getOutputStream().close(); } catch (IOException ignored) {}
            if (process.waitFor(6, TimeUnit.SECONDS)) {
                String text = readText(out, 32 * 1024);
                supported = text.contains("--standalone");
            } else {
                terminate(process);
            }
        } catch (Exception e) {
            Log.w(TAG, "supportsStandalone check failed", e);
        } finally {
            if (process != null && process.isAlive()) terminate(process);
            out.delete();
        }
        standaloneSupported = supported;
        standaloneCheckedBinary = binary;
        return supported;
    }

    private ProbeRun runProbeOnce(Context ctx, int probeGatewayPort, int attempt, boolean explicitModel) {
        File files = ctx.getFilesDir();
        File logs = new File(files, "logs");
        File log = new File(logs, "probe.log");
        String binary = OpenCodePatch.guestBinary(ctx);
        if (binary == null) return new ProbeRun(-1, "probe error: OpenCode is not installed");
        boolean standalone = supportsStandalone(ctx, binary);
        int id = ++probeCounter;
        String name = "alpine-probe-" + id;
        File hostDir = new File(files, "tmp/" + name);
        String guestDir = "/tmp/" + name;
        Process process = null;
        try {
            Rootfs.mkdirs(logs);
            Rootfs.mkdirs(hostDir);
            Rootfs.mkdirs(new File(hostDir, "home"));
            Rootfs.mkdirs(new File(hostDir, "data"));
            Rootfs.mkdirs(new File(hostDir, "config"));
            Rootfs.mkdirs(new File(hostDir, "state"));
            Rootfs.mkdirs(new File(hostDir, "cache"));
            List<String> cmd = OpenCodePatch.prootPrefix(ctx);
            cmd.addAll(Arrays.asList(
                    "/usr/bin/env", "-i",
                    "HOME=" + guestDir + "/home",
                    "XDG_DATA_HOME=" + guestDir + "/data",
                    "XDG_CONFIG_HOME=" + guestDir + "/config",
                    "XDG_STATE_HOME=" + guestDir + "/state",
                    "XDG_CACHE_HOME=" + guestDir + "/cache",
                    "PATH=/root/.opencode/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                    "LANG=C.UTF-8",
                    "TMPDIR=/tmp",
                    "TERM=dumb"));
            if (probeGatewayPort > 0) {
                String url = "http://127.0.0.1:" + probeGatewayPort;
                cmd.addAll(Arrays.asList(
                        "HTTP_PROXY=" + url,
                        "HTTPS_PROXY=" + url,
                        "http_proxy=" + url,
                        "https_proxy=" + url,
                        "NO_PROXY=127.0.0.1,localhost,::1",
                        "no_proxy=127.0.0.1,localhost,::1"));
            }
            cmd.addAll(Arrays.asList(
                    "/bin/sh", "-c",
                    "cd \"$1\" && shift && exec \"$@\"",
                    "sh", guestDir, binary, "run"));
            if (standalone) cmd.add("--standalone");
            if (explicitModel) cmd.addAll(Arrays.asList("--model", PROBE_MODEL));
            cmd.add(PROBE_PROMPT);
            ProcessBuilder pb = OpenCodePatch.guestBuilder(ctx, cmd);
            pb.redirectErrorStream(true);
            pb.redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")));
            pb.redirectOutput(ProcessBuilder.Redirect.to(log));
            process = pb.start();
            try { process.getOutputStream().close(); } catch (IOException ignored) {}
            boolean finished = process.waitFor(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            int exitCode = -1;
            if (!finished) {
                terminate(process);
                try { process.waitFor(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                String output = readText(log, 512 * 1024);
                return new ProbeRun(-1, output.isEmpty() ? "probe timed out after " + PROBE_TIMEOUT_SECONDS + "s" : output);
            }
            exitCode = process.exitValue();
            return new ProbeRun(exitCode, readText(log, 512 * 1024));
        } catch (Exception e) {
            Log.w(TAG, "Probe failed", e);
            return new ProbeRun(-1, "probe error: " + e.getMessage());
        } finally {
            if (process != null && process.isAlive()) terminate(process);
            deleteTree(hostDir);
        }
    }

    private static void terminate(Process process) {
        try { process.destroy(); } catch (Throwable ignored) {}
        try {
            if (process.isAlive()) process.destroyForcibly();
        } catch (Throwable ignored) {}
    }

    private static String readText(File file, int max) {
        if (!file.isFile()) return "";
        long length = file.length();
        int want = (int) Math.min(length, max);
        byte[] buf = new byte[want];
        try (FileInputStream in = new FileInputStream(file)) {
            if (length > want) in.skip(length - want);
            int got = 0;
            while (got < want) {
                int n = in.read(buf, got, want - got);
                if (n < 0) break;
                got += n;
            }
            return new String(buf, 0, got, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static String summarizeOutput(String raw, int exitCode) {
        String text = ANSI.matcher(raw == null ? "" : raw).replaceAll("").trim();
        if (text.isEmpty()) return exitCode < 0 ? "timed out" : "exit " + exitCode;
        String[] lines = text.split("\\n");
        String picked = "";
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("> ")) continue;
            picked = line;
            break;
        }
        if (picked.isEmpty()) picked = lines[lines.length - 1].trim();
        if (picked.length() > 160) picked = picked.substring(0, 157) + "...";
        return picked;
    }

    static boolean isQuotaText(String raw) {
        if (raw == null || raw.isEmpty()) return false;
        if (classify(raw) == Usage.QUOTA) return true;
        String text = ANSI.matcher(raw).replaceAll("");
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("rate limit") || lower.contains("rate_limit")
                || lower.contains("too many requests") || lower.contains("free usage")
                || lower.contains("usage limit") || lower.contains("free limit")
                || lower.contains("quota")) {
            return true;
        }
        return (containsWord(lower, "429") || containsWord(lower, "402"))
                && (lower.contains("limit") || lower.contains("exceeded") || lower.contains("too many")
                || lower.contains("free") || lower.contains("quota"));
    }

    static Usage classify(String raw) {
        return classify(Integer.MIN_VALUE, raw);
    }

    static Usage classify(int exitCode, String raw) {
        String text = ANSI.matcher(raw == null ? "" : raw).replaceAll("");
        String lower = text.toLowerCase(Locale.ROOT);
        String[] quotaMarkers = {
                "freeusagelimiterror", "free usage limit", "free-usage limit", "free_usage_limit",
                "freeusagelimit", "free usage reached", "usage limit reached", "daily free limit",
                "free limit reached", "quota exhausted", "free_tier_limit", "free limit"
        };
        for (String marker : quotaMarkers) if (lower.contains(marker)) return Usage.QUOTA;
        if (containsWord(lower, "429") && (containsWord(lower, "free") || containsWord(lower, "quota")
                || lower.contains("usage limit"))) return Usage.QUOTA;
        String[] nonIpMarkers = {
                "freetiererror", "free tier error", "free-tier error", "free tier is not available",
                "free tier not available", "free_tier_not_available", "not available in your region",
                "not available in your country", "region not supported", "country not supported",
                "unsupported region", "unsupported country", "unsupported client", "client version",
                "update opencode", "upgrade opencode", "upgrade to a paid", "paid plan required",
                "subscription required", "fingerprint", "invalid client"
        };
        for (String marker : nonIpMarkers) if (lower.contains(marker)) return Usage.NON_IP;
        String[] ipMarkers = {
                "ipblocked", "ip_blocked", "ip blocked", "ip address is blocked",
                "ip address has been blocked", "ip reputation", "address reputation",
                "reputation block", "abuse block", "abuse detected", "error 1020",
                "error code: 1020", "access denied |", "banned ip"
        };
        for (String marker : ipMarkers) if (lower.contains(marker)) return Usage.IP_BLOCKED;
        if (containsWord(lower, "ip") && (containsWord(lower, "blocked") || containsWord(lower, "block")
                || containsWord(lower, "banned") || containsWord(lower, "abuse"))) {
            return Usage.IP_BLOCKED;
        }
        boolean statusOk = exitCode == 0 || exitCode == Integer.MIN_VALUE;
        if (statusOk) {
            String withoutPrompt = text.replace(PROBE_PROMPT, "");
            if (WC_OK.matcher(withoutPrompt).find() || containsWord(withoutPrompt, "WC_OK")) {
                return Usage.WORKS;
            }
        }
        return Usage.UNVERIFIED;
    }

    private static boolean containsWord(String haystack, String word) {
        int from = 0;
        while (true) {
            int rel = haystack.indexOf(word, from);
            if (rel < 0) return false;
            int end = rel + word.length();
            boolean left = rel == 0 || !isWordChar(haystack.charAt(rel - 1));
            boolean right = end >= haystack.length() || !isWordChar(haystack.charAt(end));
            if (left && right) return true;
            from = rel + 1;
        }
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private static boolean isOpenCodeHost(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return false;
        try {
            URI uri = new URI(rawUrl.trim());
            String host = uri.getHost();
            if (host == null) return false;
            String lower = host.toLowerCase(Locale.ROOT);
            return lower.equals("opencode.ai") || lower.endsWith(".opencode.ai");
        } catch (Exception e) {
            return false;
        }
    }

    private static Set<String> existingTables(SQLiteDatabase db) {
        Set<String> tables = new HashSet<>();
        try (Cursor c = db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name IN "
                        + "('credential','account','control_account','account_state',"
                        + "'kv','session_v2','session_message','session_part','session_inbox')", null)) {
            while (c.moveToNext()) tables.add(c.getString(0));
        }
        return tables;
    }

    private static boolean isFreeLimitErrorJson(String data) {
        if (data == null || data.isEmpty()) return false;
        return data.contains("provider.free-limit") || data.contains("FreeUsageLimitError");
    }

    private static boolean hasMessageParts(SQLiteDatabase db, Set<String> tables, String messageId) {
        if (!tables.contains("session_part") || messageId == null) return false;
        try (Cursor c = db.rawQuery("SELECT 1 FROM session_part WHERE message_id = ? LIMIT 1",
                new String[]{messageId})) {
            return c.moveToFirst();
        }
    }

    /**
     * Clears persisted `provider.free-limit` holds and session errors in `opencode.db` so an
     * existing chat session can continue on the newly working exit without starting a new chat.
     */
    static boolean clearSessionFreeLimits(Context ctx) {
        File dbFile = new File(ctx.getFilesDir(), "rootfs/root/.local/share/opencode/opencode.db");
        if (!dbFile.isFile()) return false;
        SQLiteDatabase db = null;
        boolean changed = false;
        try {
            db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
            Set<String> tables = existingTables(db);
            db.beginTransaction();
            try {
                if (tables.contains("kv")) {
                    if (db.delete("kv", "key LIKE ? OR key LIKE ?",
                            new String[]{"%free-limit%", "%free_limit%"}) > 0) {
                        changed = true;
                    }
                }
                Set<String> affectedSessions = new HashSet<>();
                if (tables.contains("session_message")) {
                    List<String[]> candidates = new ArrayList<>();
                    try (Cursor c = db.rawQuery(
                            "SELECT id, session_id, type, data FROM session_message "
                                    + "WHERE data LIKE ? OR data LIKE ?",
                            new String[]{"%provider.free-limit%", "%FreeUsageLimitError%"})) {
                        while (c.moveToNext()) {
                            candidates.add(new String[]{c.getString(0), c.getString(1), c.getString(2), c.getString(3)});
                        }
                    }
                    for (String[] row : candidates) {
                        String msgId = row[0];
                        String sesId = row[1];
                        String type = row[2];
                        String data = row[3];
                        if (!isFreeLimitErrorJson(data)) continue;
                        if (sesId != null) affectedSessions.add(sesId);
                        if ("idle".equals(type)) {
                            if (db.delete("session_message", "id = ?", new String[]{msgId}) > 0) changed = true;
                        } else if ("assistant".equals(type)) {
                            if (!hasMessageParts(db, tables, msgId)) {
                                if (db.delete("session_message", "id = ?", new String[]{msgId}) > 0) changed = true;
                            } else {
                                try {
                                    JSONObject obj = new JSONObject(data);
                                    if (obj.has("error")) {
                                        obj.remove("error");
                                        if ("error".equals(obj.optString("finish"))) obj.put("finish", "stop");
                                        ContentValues cv = new ContentValues();
                                        cv.put("data", obj.toString());
                                        if (db.update("session_message", cv, "id = ?", new String[]{msgId}) > 0) {
                                            changed = true;
                                        }
                                    }
                                } catch (Exception ignored) {}
                            }
                        }
                    }
                }
                if (tables.contains("session_inbox") && !affectedSessions.isEmpty()) {
                    for (String sesId : affectedSessions) {
                        if (db.delete("session_inbox",
                                "session_id = ? AND (payload LIKE ? OR payload LIKE ?)",
                                new String[]{sesId, "%provider.free-limit%", "%FreeUsageLimitError%"}) > 0) {
                            changed = true;
                        }
                    }
                }
                if (tables.contains("session_v2")) {
                    ContentValues cv = new ContentValues();
                    cv.putNull("idle_outcome");
                    cv.putNull("time_suspended");
                    cv.put("resume_attempts", 0);
                    for (String sesId : affectedSessions) {
                        if (db.update("session_v2", cv, "id = ? AND idle_outcome = 'failed'",
                                new String[]{sesId}) > 0) {
                            changed = true;
                        }
                    }
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            if (changed) {
                try (Cursor c = db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null)) {
                    c.moveToFirst();
                } catch (Exception ignored) {}
            }
        } catch (Exception e) {
            Log.w(TAG, "clearSessionFreeLimits", e);
        } finally {
            if (db != null) try { db.close(); } catch (Exception ignored) {}
        }
        return changed;
    }

    /** Restarts an active background `opencode service` (when `service.json` exists) so it picks up the cleared DB and proxy. */
    static void refreshBackgroundServiceIfRunning(Context ctx) {
        OpenCodePatch.refreshBackgroundServiceIfRunning(ctx);
    }

    /**
     * Removes only the saved OpenCode free-tier identity from both `auth.json` and
     * `opencode.db`, keeping all other providers' credentials intact.
     */
    static boolean clearFreeSignIn(Context ctx) throws Exception {
        boolean cleared = false;
        File dataDir = new File(ctx.getFilesDir(), "rootfs/root/.local/share/opencode");
        File auth = new File(dataDir, "auth.json");
        if (auth.isFile()) {
            String text = readText(auth, 1024 * 1024);
            if (!text.trim().isEmpty()) {
                JSONObject obj = new JSONObject(text);
                if (obj.has("opencode")) {
                    File backup = new File(dataDir, "auth.json.wazi-backup");
                    try (FileOutputStream out = new FileOutputStream(backup)) {
                        out.write(text.getBytes(StandardCharsets.UTF_8));
                    } catch (IOException ignored) {}
                    obj.remove("opencode");
                    File partial = new File(dataDir, ".auth.json.partial");
                    try (FileOutputStream out = new FileOutputStream(partial)) {
                        out.write(obj.toString(2).getBytes(StandardCharsets.UTF_8));
                    }
                    if (!auth.delete() || !partial.renameTo(auth)) {
                        try (FileOutputStream out = new FileOutputStream(auth)) {
                            out.write(obj.toString(2).getBytes(StandardCharsets.UTF_8));
                        }
                    }
                    cleared = true;
                }
            }
        }

        File dbFile = new File(dataDir, "opencode.db");
        if (dbFile.isFile()) {
            SQLiteDatabase db = null;
            try {
                db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
                Set<String> tables = existingTables(db);
                boolean dbChanged = false;
                db.beginTransaction();
                try {
                    if (tables.contains("credential")) {
                        int n = db.delete("credential", "integration_id = ?", new String[]{"opencode"});
                        if (n > 0) dbChanged = true;
                    }
                    List<String> deletedAccountIds = new ArrayList<>();
                    if (tables.contains("account")) {
                        try (Cursor c = db.rawQuery("SELECT id, url FROM account", null)) {
                            while (c.moveToNext()) {
                                String id = c.getString(0);
                                String url = c.getString(1);
                                if (id != null && isOpenCodeHost(url)) deletedAccountIds.add(id);
                            }
                        }
                        for (String id : deletedAccountIds) {
                            if (db.delete("account", "id = ?", new String[]{id}) > 0) dbChanged = true;
                        }
                    }
                    if (tables.contains("control_account")) {
                        List<String[]> toDelete = new ArrayList<>();
                        try (Cursor c = db.rawQuery("SELECT email, url FROM control_account", null)) {
                            while (c.moveToNext()) {
                                String email = c.getString(0);
                                String url = c.getString(1);
                                if (email != null && isOpenCodeHost(url)) toDelete.add(new String[]{email, url});
                            }
                        }
                        for (String[] pair : toDelete) {
                            if (db.delete("control_account", "email = ? AND url = ?", pair) > 0) dbChanged = true;
                        }
                    }
                    if (tables.contains("account_state") && !deletedAccountIds.isEmpty()) {
                        ContentValues cv = new ContentValues();
                        cv.putNull("active_account_id");
                        cv.putNull("active_org_id");
                        for (String id : deletedAccountIds) {
                            db.update("account_state", cv, "active_account_id = ?", new String[]{id});
                        }
                    }
                    db.setTransactionSuccessful();
                } finally {
                    db.endTransaction();
                }
                if (dbChanged) {
                    try (Cursor c = db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null)) {
                        c.moveToFirst();
                    } catch (Exception ignored) {}
                    cleared = true;
                }
            } finally {
                if (db != null) try { db.close(); } catch (Exception ignored) {}
            }
        }
        return cleared;
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }
}
