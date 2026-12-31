package dev.aiwolfie.alpineterm;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.util.Log;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Dual-mode bridge connecting Alpine Terminal's native UI ({@link ChatActivity}), WebView UI
 * ({@link OpenCodeWebActivity}), and attached terminal shells ({@link AlpineSession}) to the live
 * OpenCode HTTP/SSE background server inside PRoot, plus auto-detect, installation, model
 * catalog discovery, and shared image import utilities.
 */
final class OpenCodeBridge {
    private static final String TAG = "OpenCodeBridge";
    private static final Pattern SERVE_URL = Pattern.compile(
            "https?://(?:127\\.0\\.0\\.1|localhost):\\d+");
    private static final int MAX_IMPORT_BYTES = 25 * 1024 * 1024;
    private static final int MAX_INLINE_IMAGE_BYTES = 12 * 1024 * 1024;

    private static OpenCodeBridge instance;
    private static final ExecutorService bootWorker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "alpine-opencode-boot");
        t.setDaemon(true);
        return t;
    });

    // Discovery is optional. A slow model list must not queue the next server start.
    private static final ExecutorService catalogWorker=new java.util.concurrent.ThreadPoolExecutor(
            1,1,0L,TimeUnit.MILLISECONDS,new java.util.concurrent.ArrayBlockingQueue<>(1),
            r->new Thread(r,"opencode-catalog"),new java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy());

    private static final ExecutorService defaultWorker=Executors.newSingleThreadExecutor(r -> {
        Thread t=new Thread(r,"opencode-default-model");
        t.setDaemon(true);
        return t;
    });

    static final class SessionEndpoint {
        final String loadUrl;
        final String baseUrl;
        final String password;
        String version="";

        SessionEndpoint(String loadUrl, String baseUrl, String password) {
            this.loadUrl = loadUrl;
            this.baseUrl = baseUrl;
            this.password = password;
        }
    }

    interface WebCallback {
        void onProgress(String status);
        void onReady(SessionEndpoint endpoint);
        void onError(String message);
    }

    interface BootCallback {
        void onMissingBinary();
        void onProgress(String status);
        void onConnected(SessionEndpoint endpoint);
        void onError(String message);
    }

    interface InstallCallback {
        void onState(String step, int percent, List<String> recentLines);
        void onDone(boolean ok, String message);
    }

    private static final class ToolRun {
        final String id;
        final String name;
        final long startMs = System.currentTimeMillis();
        JSONObject input = new JSONObject();
        String output = "";
        String status = "running";
        Integer exitCode;

        ToolRun(String id, String name) {
            this.id = id;
            this.name = name == null || name.isEmpty() ? "tool" : name;
        }

        String toCardJson(long endMs) {
            try {
                JSONObject card = new JSONObject();
                card.put("id", id);
                card.put("name", name);
                card.put("status", status);
                card.put("startMs",startMs);
                card.put("input", input);
                card.put("output", output == null ? "" : output);
                if (exitCode != null) card.put("exit", exitCode.intValue());
                if (endMs > startMs) card.put("durationMs", endMs - startMs);
                return card.toString();
            } catch (Exception e) {
                return "{\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"status\":\"" + status + "\"}";
            }
        }
    }

    private final Context app;
    private final Object serviceLock = new Object();
    private final ConcurrentHashMap<String, HttpURLConnection> activeStreams = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Boolean> abortedSessions = new ConcurrentHashMap<>();
    private volatile Process managedServe;

    private OpenCodeBridge(Context context) {
        this.app = context.getApplicationContext();
    }

    static synchronized OpenCodeBridge get(Context context) {
        if (instance == null) {
            instance = new OpenCodeBridge(context);
        }
        return instance;
    }

    static synchronized void shutdown() {
        if (instance == null) return;
        for (HttpURLConnection conn : instance.activeStreams.values()) {
            try { conn.disconnect(); } catch (Exception ignored) {}
        }
        instance.activeStreams.clear();
        Process p = instance.managedServe;
        instance.managedServe = null;
        if (p != null) {
            try { p.destroy(); } catch (Exception ignored) {}
        }
        WarpTunnel.get().stop();
    }

    /** Stops the OpenCode background server cleanly off the UI thread. */
    static void stopServiceAsync(Context context, Runnable onDone) {
        final Context app = context.getApplicationContext();
        Thread t = new Thread(() -> {
            try {
                shutdown();
                String binary = OpenCodePatch.guestBinary(app);
                File svc = new File(app.getFilesDir(), "rootfs/root/.local/state/opencode/service.json");
                if (binary != null && svc.isFile()) {
                    try {
                        runGuestCommand(app, 10, binary, "service", "stop");
                    } catch (Exception e) {
                        Log.w(TAG, "opencode service stop", e);
                    }
                    if (svc.isFile()) {
                        SessionEndpoint ep = readStoredEndpoint(app);
                        if (ep == null || !isPortReachable(ep.baseUrl)) svc.delete();
                    }
                }
            } finally {
                SessionService.setOpenCodeUi(app, false, null);
                if (onDone != null) onDone.run();
            }
        }, "alpine-opencode-stop");
        t.setDaemon(true);
        t.start();
    }

    static SessionEndpoint readStoredEndpoint(Context ctx) {
        File svc = new File(ctx.getFilesDir(), "rootfs/root/.local/state/opencode/service.json");
        if (!svc.isFile()) return null;
        try {
            byte[] buf = new byte[(int) Math.min(svc.length(), 16 * 1024)];
            try (FileInputStream in = new FileInputStream(svc)) {
                int n = in.read(buf);
                if (n <= 0) return null;
                JSONObject obj = new JSONObject(new String(buf, 0, n, StandardCharsets.UTF_8));
                String url = obj.optString("url", "").trim();
                String pass = obj.optString("password", "").trim();
                if (url.isEmpty()) return null;
                if (!url.endsWith("/")) url += "/";
                return new SessionEndpoint(url, url, pass);
            }
        } catch (Exception e) {
            return null;
        }
    }

    private SessionEndpoint ensureEndpoint() throws Exception {
        String binary = OpenCodePatch.guestBinary(app);
        if (binary == null) {
            throw new IOException("OpenCode is not installed yet.");
        }
        synchronized (serviceLock) {
            OpenCodePatch.migrateOnAppUpdate(app);
            boolean applied = OpenCodePatch.isApplied(app);
            EgressManager egress = EgressManager.get(app);
            if (applied || egress.autoEgress() || egress.warpActive()
                    || !EgressManager.poolLines(app).isEmpty() || EgressManager.hasProfile(app)) {
                egress.prepare();
                egress.writeProfile(app);
                egress.startWatcher(app);
            }
            JailbreakManager jb = JailbreakManager.get(app);
            if (applied || jb.isConfigured() || jb.hasActiveFileOnDisk()) {
                boolean missingActive = jb.autoJb() && (!jb.hasActiveFileOnDisk() || !jb.isInConfigOnDisk());
                jb.applyActive(missingActive, false);
            }
            AlpineMcpServer.get(app).syncConfig(app);
            OpenCodePatch.flushServiceRefreshIfDirty(app);

            SessionEndpoint stored = readStoredEndpoint(app);
            if (stored != null && isServerHealthy(stored)) {
                return stored;
            }

            String startOut = runGuestCommand(app, 25, binary, "service", "start");
            stored = readStoredEndpoint(app);
            if (stored != null && isServerHealthy(stored)) {
                return stored;
            }

            Matcher sm = SERVE_URL.matcher(startOut);
            if (sm.find()) {
                String url = sm.group(0);
                if (!url.endsWith("/")) url += "/";
                SessionEndpoint fallback = new SessionEndpoint(url, url, "");
                if (isServerHealthy(fallback)) return fallback;
            }

            throw new IOException(startOut.trim().isEmpty()
                    ? "Could not start OpenCode background service."
                    : startOut.trim());
        }
    }

    // Queue once before rendering chat. The continuation runs on the same FIFO worker.
    static Future<SessionEndpoint> beginUiBoot(Context context) {
        Context app=context.getApplicationContext();
        return bootWorker.submit(()->{
            SessionService.waitForIdleStop();
            if(isInstalling() || OpenCodePatch.guestBinary(app)==null) return null;
            return get(app).ensureEndpoint();
        });
    }

    /** Report service readiness before fetching optional model metadata. */
    static void prepareUiAsync(Context context, Future<SessionEndpoint> startup, BootCallback cb) {
        final Context app = context.getApplicationContext();
        Future<SessionEndpoint> pending=startup!=null?startup:beginUiBoot(app);
        cb.onProgress("Starting OpenCode service…");
        bootWorker.execute(() -> {
            try {
                SessionEndpoint ep=pending.get();
                if(ep==null) {
                    cb.onMissingBinary();
                    return;
                }
                cb.onConnected(ep);
            } catch (Exception e) {
                Throwable cause=e.getCause()==null?e:e.getCause();
                Log.w(TAG, "prepareUiAsync", cause);
                cb.onError(cause.getMessage()==null?cause.toString():cause.getMessage());
            }
        });
    }

    private static final Object installLock = new Object();
    private static volatile boolean installing;
    private static volatile String installStep = "Preparing Alpine…";
    private static volatile int installPercent = -1;
    private static final java.util.ArrayList<String> installLogs = new java.util.ArrayList<>();
    private static volatile InstallCallback activeInstallCb;
    static boolean isInstalling() {
        return installing;
    }

    static void detachInstallListener(InstallCallback owner) {
        synchronized (installLock) {
            if (activeInstallCb == owner) activeInstallCb = null;
        }
    }

    static void attachInstallListener(InstallCallback cb) {
        String step;
        int pct;
        List<String> snapshot;
        boolean running;
        synchronized (installLock) {
            activeInstallCb = cb;
            running = installing;
            step = installStep;
            pct = installPercent;
            snapshot = new java.util.ArrayList<>(installLogs);
        }
        if (cb != null && running) {
            cb.onState(step, pct, snapshot);
        }
    }

    private static void emitInstallLine(Context app, String rawLine, int[] lastNotifiedPct, String[] lastNotifiedStep) {
        String line = rawLine == null ? "" : rawLine.trim();
        if (line.isEmpty()) return;
        InstallCallback cb;
        String step;
        int pct;
        List<String> snapshot;
        synchronized (installLock) {
            int meter=InstallMeter.percent(line);
            if (meter>=0) {
                installPercent=meter;
                installStep = "Downloading OpenCode…";
            } else {
                String lower = line.toLowerCase(Locale.ROOT);
                if (lower.contains("bash")) installStep = "Installing bash…";
                else if (lower.contains("curl")) installStep = "Installing curl…";
                else if (lower.contains("opencode")) installStep = "Installing OpenCode…";
                if (!installStep.startsWith("Downloading")) installPercent=-1;
                if (installLogs.size() >= 4) installLogs.remove(0);
                installLogs.add(line);
            }
            cb = activeInstallCb;
            step = installStep;
            pct = installPercent;
            snapshot = new java.util.ArrayList<>(installLogs);
        }
        if (!step.equals(lastNotifiedStep[0]) || (pct >= 0 && Math.abs(pct - lastNotifiedPct[0]) >= 10)) {
            lastNotifiedStep[0] = step;
            lastNotifiedPct[0] = pct;
            String detail = pct >= 0 && step.startsWith("Downloading") ? (step + " " + pct + "%") : step;
            SessionService.setOpenCodeUi(app, true, detail);
        }
        if (cb != null) cb.onState(step, pct, snapshot);
    }

    /** Installs OpenCode directly in a background foreground-service-backed thread so switching to Terminal never interrupts it. */
    static void installOpenCodeAsync(Context context, InstallCallback cb) {
        final Context app = context.getApplicationContext();
        synchronized (installLock) {
            activeInstallCb = cb;
            if (installing) {
                String step = installStep;
                int pct = installPercent;
                List<String> snapshot = new java.util.ArrayList<>(installLogs);
                if (cb != null) cb.onState(step, pct, snapshot);
                return;
            }
            installing = true;
            installStep = "Preparing Alpine…";
            installPercent = -1;
            installLogs.clear();
        }
        SessionService.setOpenCodeUi(app, true, "Installing OpenCode…");
        if (cb != null) cb.onState("Preparing Alpine…", -1, java.util.Collections.emptyList());

        Thread t = new Thread(() -> {
            Process process = null;
            boolean ok = false;
            String resultMsg = "OpenCode install interrupted.";
            try {
                File files = app.getFilesDir();
                Rootfs.ensure(app,
                        new File(files, "rootfs"),
                        new File(files, "tmp"),
                        new File(files, "proot"),
                        new File(files, "shared"));
                File online = AlpineSession.syncOnlineAssets(app);
                if (!new File(online, ".runtime-ready").isFile()) {
                    List<String> rt = OpenCodePatch.prootPrefix(app);
                    int pIdx = rt.indexOf("/proc");
                    if (pIdx > 0) rt.subList(pIdx - 1, pIdx + 1).clear();
                    rt.addAll(Arrays.asList("/usr/bin/env", "-i", "HOME=/root",
                            "PATH=/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin",
                            "/bin/sh", "/opt/alpine-online/runtime.sh"));
                    Process rtp = OpenCodePatch.guestBuilder(app, rt)
                            .redirectErrorStream(true)
                            .redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")))
                            .start();
                    try { rtp.getOutputStream().close(); } catch (IOException ignored) {}
                    rtp.waitFor();
                }

                List<String> cmd = OpenCodePatch.prootPrefix(app);
                cmd.addAll(Arrays.asList(
                        "/usr/bin/env", "-i",
                        "HOME=/root",
                        "PATH=/root/.opencode/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                        "LANG=C.UTF-8",
                        "TMPDIR=/tmp",
                        "TERM=dumb"));
                cmd.addAll(EgressManager.proxyEnv(app));
                cmd.addAll(Arrays.asList(
                        "/bin/sh", "-c",
                        "/bin/sh /opt/alpine-online/setup.sh && install-opencode"));

                ProcessBuilder pb = OpenCodePatch.guestBuilder(app, cmd);
                pb.redirectErrorStream(true);
                pb.redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")));
                process = pb.start();
                int[] lastNotifiedPct = {-1};
                String[] lastNotifiedStep = {""};
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        String clean = line.replaceAll("\\u001B(?:\\[[0-9;?]*[ -/]*[@-~]|[@-Z\\\\-_])", "").trim();
                        if (!clean.isEmpty()) emitInstallLine(app, clean, lastNotifiedPct, lastNotifiedStep);
                    }
                }
                int code = process.waitFor();
                boolean installed = OpenCodePatch.guestBinary(app) != null;
                if (code == 0 && installed) {
                    AlpineMcpServer mcp = AlpineMcpServer.get(app);
                    if (mcp.enabled()) mcp.syncConfig(app);
                    ok = true;
                    resultMsg = "OpenCode installed.";
                } else {
                    resultMsg = "Installer exited with code " + code
                            + (installed ? "." : " (binary not found).");
                }
            } catch (Exception e) {
                resultMsg = e.getMessage() == null ? e.toString() : e.getMessage();
            } finally {
                if (process != null && process.isAlive()) process.destroyForcibly();
                InstallCallback listener;
                synchronized (installLock) {
                    installing = false;
                    listener = activeInstallCb;
                    activeInstallCb = null;
                }
                if (ok) {
                    SessionService.setOpenCodeUi(app, true, "OpenCode installed");
                } else {
                    SessionService.setOpenCodeUi(app, false, null);
                }
                if (listener != null) listener.onDone(ok, resultMsg);
            }
        }, "alpine-opencode-install");
        t.setDaemon(true);
        t.start();
    }

    /** Connects to the OpenCode server and creates a one-time pairing URL for {@link OpenCodeWebActivity}. */
    static void connectWebAsync(Context context, WebCallback cb) {
        final Context app = context.getApplicationContext();
        bootWorker.execute(() -> {
            try {
                if (OpenCodePatch.guestBinary(app) == null) {
                    cb.onError("OpenCode is not installed yet.\nUse OpenCode Chat or run install-opencode in Terminal.");
                    return;
                }
                cb.onProgress("Preparing egress gateway, MCP bridge & Auto JB…");
                OpenCodeBridge bridge = get(app);
                SessionEndpoint ep = bridge.ensureEndpoint();

                cb.onProgress("Generating session login link…");
                String loadUrl = ep.baseUrl;
                try {
                    JSONObject pair = bridge.requestJson(ep, "POST", "/api/pair", new JSONObject());
                    String code = pair == null ? "" : pair.optString("code", "").trim();
                    if (!code.isEmpty()) {
                        loadUrl = ep.baseUrl + "auth/connect/" + code;
                    }
                } catch (Exception e) {
                    Log.w(TAG, "POST /api/pair fallback", e);
                }
                cb.onReady(new SessionEndpoint(loadUrl, ep.baseUrl, ep.password));
            } catch (Exception e) {
                Log.w(TAG, "connectWebAsync", e);
                cb.onError(e.getMessage() == null ? e.toString() : e.getMessage());
            }
        });
    }

    /** Queries `/api/model` and `/api/model/default` so the UI lists live models + thinking levels. */
    JSONObject catalog() throws Exception {
        SessionEndpoint ep = ensureEndpoint();
        return fetchCatalog(ep);
    }

    void discoverModels(SessionEndpoint endpoint, java.util.function.Consumer<JSONObject> callback) {
        catalogWorker.execute(() -> {
            JSONObject result=null;
            try {
                result=endpoint==null ? catalog() : fetchCatalog(endpoint);
            } catch(Exception e) {
                Log.w(TAG,"Model discovery failed",e);
            }
            callback.accept(result);
        });
    }

    private String defaultModel(SessionEndpoint ep) {
        try {
            JSONObject response=requestJson(ep,"GET","/api/model/default",null);
            JSONObject model=response==null?null:response.optJSONObject("data");
            if(model!=null && !model.optString("id","").isEmpty())
                return model.optString("providerID","opencode")+"/"+model.optString("id");
        } catch(Exception e) { Log.d(TAG,"Default model unavailable"); }
        return "";
    }

    private JSONObject fetchCatalog(SessionEndpoint ep) throws Exception {
        JSONObject out=new JSONObject();
        JSONArray models=new JSONArray();
        Future<String> selected=defaultWorker.submit(()->defaultModel(ep));
        JSONArray data;
        try {
            JSONObject raw=requestJson(ep,"GET","/api/model",null);
            data=raw==null?null:raw.optJSONArray("data");
            // Keep slow default selections. The HTTP request already has a bounded timeout.
            out.put("default",selected.get());
        } finally {
            if(!selected.isDone()) selected.cancel(true);
        }
        if (data != null) {
            for (int i = 0; i < data.length(); i++) {
                JSONObject m = data.optJSONObject(i);
                if (m == null) continue;
                String id = m.optString("id", "");
                String providerId = m.optString("providerID", "opencode");
                if (id.isEmpty()) continue;
                JSONObject item = new JSONObject();
                item.put("id", id);
                item.put("providerID", providerId);
                item.put("fullId", providerId + "/" + id);
                item.put("name", ModelDiscovery.label(m.optString("name", ""),id));
                if (m.has("limit")) item.put("limit",m.opt("limit"));
                if (m.has("contextWindow")) item.put("contextWindow",m.opt("contextWindow"));
                if (m.has("context")) item.put("context",m.opt("context"));

                JSONObject caps = m.optJSONObject("capabilities");
                boolean hasImage = false;
                boolean hasTools = false;
                if (caps != null) {
                    hasTools = caps.optBoolean("tools", false);
                    JSONArray inputs = caps.optJSONArray("input");
                    if (inputs != null) {
                        for (int k = 0; k < inputs.length(); k++) {
                            if ("image".equals(inputs.optString(k))) { hasImage = true; break; }
                        }
                    }
                }
                item.put("image", hasImage);
                item.put("tools", hasTools);

                JSONArray variantsOut = new JSONArray();
                JSONArray variantsRaw = m.optJSONArray("variants");
                if (variantsRaw != null) {
                    for (int k = 0; k < variantsRaw.length(); k++) {
                        Object v = variantsRaw.opt(k);
                        if (v instanceof JSONObject) {
                            String vid = ((JSONObject) v).optString("id", "").trim();
                            if (!vid.isEmpty()) variantsOut.put(vid);
                        } else if (v instanceof String) {
                            String vid = ((String) v).trim();
                            if (!vid.isEmpty()) variantsOut.put(vid);
                        }
                    }
                }
                item.put("variants", variantsOut);
                models.put(item);
            }
        }
        out.put("models", models);
        return out;
    }

    /** Configures a terminal shell {@link ProcessBuilder} in the session's folder without running OpenCode TUI inside it. */
    void attach(Context context, ProcessBuilder pb, String openCodeId, String projectDir) throws IOException {
        SessionEndpoint ep = readStoredEndpoint(context);
        List<String> cmd = pb.command();
        int shIdx = cmd.indexOf("/bin/sh");
        if (shIdx > 0) {
            List<String> proxyVars = EgressManager.proxyEnv(context);
            for (int i = proxyVars.size() - 1; i >= 0; i--) {
                cmd.add(shIdx, proxyVars.get(i));
            }
        }

        String dir = (projectDir == null || projectDir.trim().isEmpty()) ? "/root" : projectDir.trim();
        StringBuilder script = new StringBuilder();
        script.append("/bin/sh /opt/alpine-online/setup.sh >/dev/null 2>&1 || true; ");
        script.append("cd ").append(shQuote(dir)).append(" 2>/dev/null || cd /root; ");
        if (ep != null) {
            String cleanUrl = ep.baseUrl.endsWith("/")
                    ? ep.baseUrl.substring(0, ep.baseUrl.length() - 1) : ep.baseUrl;
            script.append("export OPENCODE_SERVER=").append(shQuote(cleanUrl)).append("; ");
            if (ep.password != null && !ep.password.isEmpty()) {
                script.append("export OPENCODE_SERVER_PASSWORD=").append(shQuote(ep.password)).append("; ");
            }
        }
        if (openCodeId != null && !openCodeId.trim().isEmpty()) {
            script.append("export OPENCODE_SESSION=").append(shQuote(openCodeId.trim())).append("; ");
        }
        script.append("exec /bin/sh -l");

        if (!cmd.isEmpty()) {
            cmd.set(cmd.size() - 1, script.toString());
        }
    }

    String create(String dir) throws Exception {
        return create(ensureEndpoint(),dir);
    }

    private String create(SessionEndpoint ep,String dir) throws Exception {
        JSONObject body = new JSONObject();
        if (dir != null && !dir.trim().isEmpty()) {
            body.put("location", new JSONObject().put("directory", dir.trim()));
        }
        JSONObject res = requestJson(ep, "POST", "/api/session", body);
        JSONObject data = res == null ? null : res.optJSONObject("data");
        String id = data == null ? "" : data.optString("id", "").trim();
        if (id.isEmpty()) throw new IOException("Server did not return a session ID.");
        return id;
    }

    String generateAiTitle(String sid) {
        if (sid == null || sid.trim().isEmpty()) return "";
        String cleanSid = sid.trim();
        try {
            SessionEndpoint ep = ensureEndpoint();
            JSONObject existing = sessionInfo(ep,cleanSid);
            String cur = existing == null ? "" : existing.optString("title", "").trim();
            if (!cur.isEmpty() && !"New session".equals(cur) && !"Session".equals(cur)
                    && !"Alpine Chat".equals(cur)) {
                return cur;
            }
            JSONObject res = requestJson(ep, "POST", "/api/session/" + cleanSid + "/generate",
                    new JSONObject().put("prompt",
                            "Generate a concise 3 to 5 word title summarizing this conversation. Reply with ONLY the title and no quotes."));
            JSONObject data = res == null ? null : res.optJSONObject("data");
            String generated = data == null ? "" : data.optString("text", "");
            generated = generated.replaceAll("[\"`*#\\r\\n]+", " ").replaceAll("\\s+", " ").trim();
            if (generated.length() > 52) {
                int sp = generated.lastIndexOf(' ', 52);
                generated = generated.substring(0, sp > 16 ? sp : 52);
            }
            if (!generated.isEmpty()) {
                rename(cleanSid, generated);
                return generated;
            }
        } catch (Exception e) {
            Log.w(TAG, "generateAiTitle: " + e.getMessage());
        }
        return "";
    }

    void rename(String sid, String title) {
        if (sid == null || sid.trim().isEmpty() || title == null || title.trim().isEmpty()) return;
        try {
            SessionEndpoint ep = readStoredEndpoint(app);
            if (ep == null) return;
            requestJson(ep, "PATCH", "/api/session/" + sid.trim(),
                    new JSONObject().put("title", title.trim()));
        } catch (Exception e) {
            Log.w(TAG, "rename skipped: " + e.getMessage());
        }
    }

    boolean deleteSession(String sid) {
        if (sid == null || sid.trim().isEmpty()) return false;
        try {
            SessionEndpoint ep = readStoredEndpoint(app);
            if (ep == null) ep = ensureEndpoint();
            requestJson(ep, "DELETE", "/api/session/" + sid.trim(), null);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "deleteSession skipped: " + e.getMessage());
            return false;
        }
    }

    JSONObject sessionInfo(String sid) {
        if (sid == null || sid.trim().isEmpty()) return null;
        try {
            return sessionInfo(ensureEndpoint(),sid);
        } catch (Exception e) {
            return null;
        }
    }

    private JSONObject sessionInfo(SessionEndpoint ep,String sid) throws Exception {
        JSONObject res=requestJson(ep,"GET","/api/session/"+sid.trim(),null);
        return res==null?null:res.optJSONObject("data");
    }

    JSONArray sessions() throws Exception {
        return sessions(false);
    }

    JSONArray sessions(boolean all) throws Exception {
        SessionEndpoint ep = ensureEndpoint();
        JSONArray src = null;
        for (int limit = 50; limit > 0; limit *= 4) {
            try {
                JSONObject res = requestJson(ep, "GET", "/api/session?limit=" + limit + "&order=desc", null);
                JSONArray page = res == null ? null : res.optJSONArray("data");
                if (page == null || (src != null && page.length() <= src.length())) break;
                src = page;
                if (!all || page.length() < limit || limit > Integer.MAX_VALUE / 4) break;
            } catch (Exception ex) {
                if (src == null) throw ex;
                break;
            }
        }
        JSONArray out = new JSONArray();
        if (src == null) return out;
        for (int i = 0; i < src.length(); i++) {
            JSONObject row = src.optJSONObject(i);
            if (row == null) continue;
            JSONObject norm = new JSONObject(row.toString());
            if (!norm.has("directory") || norm.optString("directory", "").isEmpty()) {
                JSONObject loc = norm.optJSONObject("location");
                norm.put("directory", loc == null ? "/root" : loc.optString("directory", "/root"));
            }
            if (norm.optString("title", "").trim().isEmpty()) {
                norm.put("title", "Session");
            }
            out.put(norm);
        }
        return out;
    }

    static final class Snapshot {
        final JSONArray rows;
        final JSONObject info;
        Snapshot(JSONArray rows,JSONObject info) { this.rows=rows; this.info=info; }
    }

    Snapshot snapshot(SessionEndpoint connected,String sid) throws Exception {
        SessionEndpoint ep=connected==null?ensureEndpoint():connected;
        JSONArray rows=decodeHistory(historyItems(ep,sid.trim()));
        JSONObject info=null;
        try { info=sessionInfo(ep,sid); } catch(Exception ignored) {}
        return new Snapshot(rows,info);
    }

    void compact(String sid) throws Exception {
        JSONObject result=requestJson(ensureEndpoint(),"POST","/api/session/"+sid+"/compact",new JSONObject());
        if(result==null || !result.has("data"))throw new IOException("Summary request was not confirmed");
        trimHistory();
    }
    private static volatile RecentHistory cachedHistory;
    static void trimHistory(){cachedHistory=null;}
    private static final class RecentHistory {
        final String key;
        final JSONArray rows;
        final long time;
        RecentHistory(String key,JSONArray rows){
            this.key=key;this.rows=rows;time=android.os.SystemClock.elapsedRealtime();
        }
    }
    private JSONArray historyItems(SessionEndpoint ep,String sid) throws Exception {
        String key=ep.baseUrl+"|"+sid;
        RecentHistory cache=cachedHistory;
        if(cache!=null && cache.key.equals(key) && android.os.SystemClock.elapsedRealtime()-cache.time<60000){
            try {
                JSONObject page=requestJson(ep,"GET","/api/session/"+sid+"/message?order=desc&limit=32",null);
                JSONArray latest=page.optJSONArray("data");
                if(latest!=null && latest.length()==32){
                    int start=-1;
                    String oldest=latest.getJSONObject(31).getString("id");
                    for(int i=cache.rows.length()-2;i>=0;i--){
                        if(!oldest.isEmpty() && oldest.equals(cache.rows.getJSONObject(i).optString("id"))){start=i;break;}
                    }
                    if(start>=0 && cache.rows.length()-start<=32){
                        boolean matches=true;
                        for(int i=start;i<cache.rows.length();i++){
                            String id=cache.rows.getJSONObject(i).getString("id");
                            if(id.isEmpty()||!id.equals(latest.getJSONObject(31-(i-start)).optString("id"))){matches=false;break;}
                        }
                        if(matches){
                            JSONArray merged=new JSONArray();
                            for(int i=0;i<start;i++)merged.put(cache.rows.get(i));
                            for(int i=31;i>=0;i--)merged.put(latest.get(i));
                            return merged;
                        }
                    }
                }
            } catch(Exception unsupported){ /* Retry with full history. */ }
        }
        JSONArray items=null;
        // Some servers cap the page size. Stop if increasing the limit no longer helps.
        for(int limit=200;limit<=3200;limit*=2) {
            try {
                JSONObject res=requestJson(ep,"GET","/api/session/"+sid+"/message?order=asc&limit="+limit,null);
                JSONArray page=res==null?null:res.optJSONArray("data");
                if(page==null || (items!=null && page.length()<=items.length())) break;
                items=page;
                if(items.length()<limit) break;
            } catch(Exception e) {
                if(items==null) throw e;
                break;
            }
        }
        if(items!=null && items.length()>32 && items.length()<1000 && items.toString().length()<1000000)
            cachedHistory=new RecentHistory(key,items);
        else trimHistory();
        return items;
    }

    private JSONArray decodeHistory(JSONArray items) throws Exception {
        JSONArray out=new JSONArray();
        if (items == null) return out;
        String responseModel="";
        for (int i = 0; i < items.length(); i++) {
            JSONObject m = items.optJSONObject(i);
            if (m == null) continue;
            String type = m.optString("type", "");
            if ("user".equals(type)) {
                ReplyFooter.finish(out,responseModel);
                responseModel="";
                String text = m.optString("text", "");
                int marker=text.lastIndexOf("\n\n[Alpine project context]\n");
                if(marker>=0) text=text.substring(0,marker);
                JSONArray files = m.optJSONArray("files");
                JSONArray imgPaths = new JSONArray();
                StringBuilder suffix = new StringBuilder(text);
                if (files != null) {
                    for (int f = 0; f < files.length(); f++) {
                        JSONObject file = files.optJSONObject(f);
                        if (file == null) continue;
                        String name = file.optString("name", file.optString("mime", "attachment"));
                        String saved = resolveOrCacheUserFile(file, m.optString("id", "u"), f);
                        if (saved != null) {
                            imgPaths.put(saved);
                        } else {
                            if (suffix.length() > 0) suffix.append('\n');
                            suffix.append("↳ ").append(name);
                        }
                    }
                }
                if (suffix.length() > 0 || imgPaths.length() > 0) {
                    JSONArray row = new JSONArray().put("user").put(suffix.toString());
                    if (imgPaths.length() > 0) row.put(imgPaths);
                    out.put(row);
                }
            } else if ("assistant".equals(type)) {
                JSONArray content = m.optJSONArray("content");
                if (content == null) continue;
                int before=out.length();
                StringBuilder txt = new StringBuilder();
                for (int c = 0; c < content.length(); c++) {
                    JSONObject part = content.optJSONObject(c);
                    if (part == null) continue;
                    String pType = part.optString("type", "");
                    if ("text".equals(pType)) {
                        String t = part.optString("text", "");
                        if (!t.isEmpty()) txt.append(t);
                    } else if ("reasoning".equals(pType)) {
                        if(txt.length()>0) {
                            out.put(new JSONArray().put("reply").put(txt.toString()));
                            txt.setLength(0);
                        }
                        String rt = part.optString("text", "").trim();
                        if (!rt.isEmpty()) {
                            JSONObject rJson = new JSONObject();
                            rJson.put("id", m.optString("id", "") + ":r:" + c);
                            rJson.put("text", rt);
                            JSONObject tm = part.optJSONObject("time");
                            if(tm!=null) rJson.put("startMs",tm.optLong("created",0));
                            if (tm != null && tm.has("created") && tm.has("completed")) {
                                long dur = tm.optLong("completed") - tm.optLong("created");
                                if (dur > 0) rJson.put("durationMs", dur);
                            }
                            out.put(new JSONArray().put("thought").put(rJson.toString()));
                        }
                    } else if ("tool".equals(pType)) {
                        if (txt.length() > 0) {
                            out.put(new JSONArray().put("reply").put(txt.toString()));
                            txt.setLength(0);
                        }
                        JSONObject card = toolPartToCard(part);
                        if (card != null) {
                            out.put(new JSONArray().put("tool_card").put(card.toString()));
                        }
                    }
                }
                if (txt.length() > 0) {
                    out.put(new JSONArray().put("reply").put(txt.toString()));
                }
                for(int r=before;r<out.length();r++) {
                    if("reply".equals(out.optJSONArray(r).optString(0))) responseModel=ReplyFooter.model(m);
                }
                if(m.optJSONObject("error")!=null) responseModel="";
            } else if ("idle".equals(type) && "failed".equals(m.optString("outcome", ""))) {
                responseModel="";
                JSONObject err = m.optJSONObject("error");
                String msg = err == null ? "" : err.optString("message", "");
                if (!msg.isEmpty()) out.put(new JSONArray().put("error").put(msg));
            }
        }
        ReplyFooter.repair(out);
        ReplyFooter.finish(out,responseModel);
        return out;
    }

    private String resolveOrCacheUserFile(JSONObject file, String msgId, int idx) {
        JSONObject src = file.optJSONObject("source");
        if (src != null && "uri".equals(src.optString("type"))) {
            String uri = src.optString("uri", "");
            if (uri.startsWith("file://")) {
                String gp = uri.substring("file://".length());
                File f = resolveGuestFile(app, gp);
                if (f != null && f.isFile()) return gp;
            }
        }
        String mime = file.optString("mime", "");
        String b64 = file.optString("data", "");
        if (mime.startsWith("image/") && !b64.isEmpty()) {
            try {
                String ext = mime.contains("png") ? ".png" : mime.contains("webp") ? ".webp" : ".jpg";
                String safeId = msgId.replaceAll("[^A-Za-z0-9_-]", "_");
                File cacheDir = new File(app.getFilesDir(), "rootfs/root/.cache/alpine-chat-media");
                Rootfs.mkdirs(cacheDir);
                String fileName = safeId + "-" + idx + ext;
                File out = new File(cacheDir, fileName);
                if (!out.isFile() || out.length() == 0) {
                    byte[] raw = Base64.decode(b64, Base64.DEFAULT);
                    if (raw != null && raw.length > 0 && raw.length <= MAX_INLINE_IMAGE_BYTES) {
                        try (FileOutputStream fos = new FileOutputStream(out)) {
                            fos.write(raw);
                        }
                    }
                }
                if (out.isFile() && out.length() > 0) {
                    return "/root/.cache/alpine-chat-media/" + fileName;
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    private static JSONObject toolPartToCard(JSONObject part) {
        try {
            JSONObject card = new JSONObject();
            String id = part.optString("id", "");
            String name = part.optString("name", "tool");
            card.put("id", id);
            card.put("name", name);
            JSONObject state = part.optJSONObject("state");
            String status = state == null ? "done" : state.optString("status", "done");
            if ("completed".equals(status)) card.put("status", "ok");
            else if ("error".equals(status)) card.put("status", "error");
            else card.put("status", status);

            if (state != null) {
                Object rawInput = state.opt("input");
                if (rawInput instanceof JSONObject) {
                    card.put("input", rawInput);
                } else if (rawInput instanceof String && !((String) rawInput).isEmpty()) {
                    card.put("input", new JSONObject().put("raw", rawInput));
                }
                StringBuilder outText = new StringBuilder();
                JSONArray contents = state.optJSONArray("content");
                if (contents != null) {
                    for (int i = 0; i < contents.length(); i++) {
                        JSONObject item = contents.optJSONObject(i);
                        if (item != null && "text".equals(item.optString("type"))) {
                            String t = item.optString("text", "");
                            if (!t.isEmpty()) {
                                if (outText.length() > 0) outText.append('\n');
                                outText.append(t);
                            }
                        }
                    }
                }
                JSONObject err = state.optJSONObject("error");
                if (err != null) {
                    String em = extractErrorText(err);
                    if (!em.isEmpty()) {
                        if (outText.length() > 0) outText.append('\n');
                        outText.append(em);
                    }
                }
                card.put("output", outText.toString());
                JSONObject meta = state.optJSONObject("metadata");
                if (meta != null && meta.has("exit")) {
                    card.put("exit", meta.optInt("exit"));
                }
            }
            JSONObject tm = part.optJSONObject("time");
            if (tm != null && tm.has("completed")) {
                long start = tm.has("ran") ? tm.optLong("ran") : tm.optLong("created");
                card.put("startMs",start);
                long dur = tm.optLong("completed") - start;
                if (start > 0 && dur > 0) card.put("durationMs", dur);
            }
            return card;
        } catch (Exception e) {
            return null;
        }
    }

    static final class BeforePromptDisconnect extends IOException {
        BeforePromptDisconnect(Throwable cause) {
            super("Could not connect to OpenCode updates. Prompt not sent.",cause);
        }
    }

    private static final class QuotaLimitException extends IOException {
        QuotaLimitException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private static String cachedDefaultModel(Context ctx) {
        try {
            String raw = ctx.getSharedPreferences("chat", Context.MODE_PRIVATE).getString("cachedCatalog", "{}");
            return new JSONObject(raw).optString("default", "").trim();
        } catch (Exception ignored) {
            return "";
        }
    }

    void send(String sid, String dir, String agent, String model, String prompt,
              List<String> files, BiConsumer<String, String> event, Approvals approvals) throws Exception {
        String syncModel = (model == null || model.trim().isEmpty()) ? cachedDefaultModel(app) : model;
        JailbreakManager.get(app).syncModelFromUi(syncModel);
        SessionEndpoint ep = ensureEndpoint();
        if (syncModel.isEmpty()) {
            String serverDefault = defaultModel(ep);
            if (!serverDefault.isEmpty()) {
                JailbreakManager.get(app).syncModelFromUi(serverDefault);
                OpenCodePatch.flushServiceRefreshIfDirty(app);
            }
        }
        String sessionId = sid == null ? "" : sid.trim();
        if (sessionId.isEmpty()) {
            sessionId = create(ep,dir);
        }
        abortedSessions.remove(sessionId);
        event.accept("session", sessionId);
        if(approvals!=null){
            android.content.SharedPreferences prefs=app.getSharedPreferences("chat",Context.MODE_PRIVATE);
            String marker="rules:"+sessionId;
            if(approvals!=Approvals.CONFIG || prefs.getBoolean(marker,false)){
                if(approvals!=Approvals.CONFIG)prefs.edit().putBoolean(marker,true).apply();
                try {
                    requestJson(ep,"PATCH","/api/session/"+sessionId,
                        new JSONObject().put("permissions",approvals.rules(agent)));
                }catch(Exception e){
                    throw new IOException("Could not apply OpenCode approvals. No prompt was sent.",e);
                }
                if(approvals==Approvals.CONFIG)prefs.edit().remove(marker).apply();
            }
        }

        JSONObject body = new JSONObject();
        String text = (prompt == null || prompt.trim().isEmpty())
                ? "Please inspect the attached image/file." : prompt;
        body.put("text", text);
        if (files != null && !files.isEmpty()) {
            JSONArray attachments = new JSONArray();
            for (String path : files) {
                if (path == null || path.trim().isEmpty()) continue;
                attachments.put(buildFileAttachment(path.trim()));
            }
            if (attachments.length() > 0) body.put("files", attachments);
        }

        final AtomicBoolean emitted = new AtomicBoolean(false);
        final BiConsumer<String, String> tracked = (kind, value) -> {
            if ("reply".equals(kind) || "stream".equals(kind)
                    || "tool_card".equals(kind) || "recovered".equals(kind)) {
                emitted.set(true);
            }
            event.accept(kind, value);
        };

        for (int attempt = 0; attempt < 3; attempt++) {
            emitted.set(false);
            try {
                sendOnce(ep, sessionId, agent, model, text, body, tracked);
                return;
            } catch (QuotaLimitException q) {
                EgressManager egress = EgressManager.get(app);
                if (Boolean.TRUE.equals(abortedSessions.get(sessionId)) || !egress.canAutoRotate()) {
                    throw new IOException(q.getMessage(), q);
                }
                if (attempt >= 2 || emitted.get()) {
                    if (emitted.get()) {
                        egress.rotate(app, false, new EgressManager.Listener() {
                            @Override public void onProgress(String message) {}
                            @Override public void onDone(boolean ok, String message) {}
                        });
                    }
                    throw new IOException(q.getMessage(), q);
                }
                event.accept("activity", "Usage limit hit · rotating exit…");
                EgressManager.RotateResult rot = egress.rotateBlocking(app, false, new EgressManager.Listener() {
                    @Override public void onProgress(String message) {
                        event.accept("activity", message);
                    }
                    @Override public void onDone(boolean ok, String message) {}
                });
                if (!rot.ok || Boolean.TRUE.equals(abortedSessions.get(sessionId))) {
                    throw new IOException(q.getMessage()
                            + (rot.message.isEmpty() ? "" : "\nAuto-rotation failed: " + rot.message), q);
                }
                event.accept("activity", rot.message + " · retrying");
                ep = ensureEndpoint();
            }
        }
    }

    void replyPermission(String sid,String rid,boolean allow)throws Exception{
        if(!sid.matches("[a-zA-Z0-9_-]+") || !rid.matches("per[a-zA-Z0-9_-]+"))
            throw new IOException("Invalid permission request");
        requestJson(ensureEndpoint(),"POST","/api/session/"+sid+"/permission/"+rid+"/reply",
                new JSONObject().put("decision",allow?"once":"reject"));
    }

    private void sendOnce(SessionEndpoint ep, String targetSid, String agent, String model,
                          String text, JSONObject body, BiConsumer<String, String> event) throws Exception {
        if (agent != null && !agent.trim().isEmpty()) {
            try {
                requestJson(ep, "POST", "/api/session/" + targetSid + "/agent",
                        new JSONObject().put("agent", agent.trim()));
            } catch (Exception e) {
                Log.w(TAG, "set agent failed: " + e.getMessage());
            }
        }

        if (model != null && !model.trim().isEmpty()) {
            JSONObject modelRef = parseModelRef(model.trim());
            if (modelRef != null) {
                requestJson(ep, "POST", "/api/session/" + targetSid + "/model",
                        new JSONObject().put("model", modelRef));
            }
        }

        final CountDownLatch connectedLatch = new CountDownLatch(1);
        final CountDownLatch doneLatch = new CountDownLatch(1);
        final AtomicReference<Throwable> streamError = new AtomicReference<>();
        final AtomicReference<String> assistantId = new AtomicReference<>("");

        final java.util.concurrent.atomic.AtomicLong lastSessionEvent =
                new java.util.concurrent.atomic.AtomicLong(android.os.SystemClock.elapsedRealtime());
        Thread sseThread = new Thread(() -> streamEvents(
                ep, targetSid, connectedLatch, doneLatch, event, streamError, assistantId, lastSessionEvent), "opencode-sse-" + targetSid);
        sseThread.setDaemon(true);
        sseThread.start();

        if (!connectedLatch.await(7, TimeUnit.SECONDS) || streamError.get() != null
                || doneLatch.getCount() == 0) {
            closeStream(targetSid);
            sseThread.join(1200);
            if (!sseThread.isAlive()) throw new BeforePromptDisconnect(streamError.get());
            throw new IOException("Connection timeout. No prompt was submitted.",streamError.get());
        }
        if (Boolean.TRUE.equals(abortedSessions.get(targetSid))) {
            closeStream(targetSid);
            return;
        }

        final long streamStart=lastSessionEvent.get();
        final long submittedAt=System.currentTimeMillis();
        try {
            requestJson(ep, "POST", "/api/session/" + targetSid + "/prompt", body);
        } catch (Exception e) {
            // A slow HTTP acknowledgement must not cancel a live session stream.
            if (transportLoss(e) && (doneLatch.getCount()==0 || !assistantId.get().isEmpty()
                    || lastSessionEvent.get()>streamStart)) {
                event.accept("activity","Checking accepted turn");
            } else {
                closeStream(targetSid);
                if (transportLoss(e)) {
                    sseThread.join(1000);
                    if (recoverReply(targetSid,assistantId.get(),submittedAt,text,event)) return;
                }
                String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                if (isQuotaMessage(msg)) {
                    try { EgressManager.clearSessionFreeLimits(app); } catch (Exception ignored) {}
                    throw new QuotaLimitException(msg, e);
                }
                throw new IOException(msg, e);
            }
        }

        long lastCheck=streamStart;
        while (!doneLatch.await(5, TimeUnit.SECONDS)) {
            if (Boolean.TRUE.equals(abortedSessions.get(targetSid))) {
                closeStream(targetSid);
                return;
            }
            long now=android.os.SystemClock.elapsedRealtime();
            long observed=lastSessionEvent.get();
            // An open event socket can miss the final event. Check only idle sessions,
            // and discard the read if any newer session activity arrived meanwhile.
            if(now-observed>=60000 && now-lastCheck>=60000) {
                lastCheck=now;
                String saved=completedTurn(ep,targetSid,assistantId.get(),submittedAt,text);
                if(saved!=null && observed==lastSessionEvent.get() && doneLatch.getCount()!=0
                        && !Boolean.TRUE.equals(abortedSessions.get(targetSid))) {
                    closeStream(targetSid);
                    if(doneLatch.await(2,TimeUnit.SECONDS)) {
                        if(streamError.get()!=null && !Boolean.TRUE.equals(abortedSessions.get(targetSid)))
                            event.accept("recovered",saved);
                        return;
                    }
                }
            }
            if (!ReplyState.streamExpired(android.os.SystemClock.elapsedRealtime()-lastSessionEvent.get())) continue;
            closeStream(targetSid);
            sseThread.join(1000);
            if (doneLatch.getCount()==0 && streamError.get()==null) return;
            if (recoverReply(targetSid,assistantId.get(),submittedAt,text,event)) return;
            throw new IOException("No session updates for 30 minutes. Check the session before resending.");
        }
        Throwable err = streamError.get();
        if (err != null && !Boolean.TRUE.equals(abortedSessions.get(targetSid))) {
            String msg = err.getMessage() == null ? err.toString() : err.getMessage();
            if (isQuotaMessage(msg)) {
                try { EgressManager.clearSessionFreeLimits(app); } catch (Exception ignored) {}
                throw new QuotaLimitException(msg, err);
            }
            if (transportLoss(err) && recoverReply(targetSid,assistantId.get(),submittedAt,text,event)) return;
            if (err instanceof Exception) throw (Exception) err;
            throw new IOException(msg, err);
        }
    }

    private String completedTurn(SessionEndpoint ep,String sid,String assistantId,long submittedAt,String prompt) {
        try {
            JSONObject active=requestJson(ep,"GET","/api/session/active",null);
            JSONObject sessions=active==null?null:active.optJSONObject("data");
            if(sessions==null || sessions.has(sid)) return null;
            JSONObject recent=requestJson(ep,"GET","/api/session/"+sid+"/message?order=desc&limit=1",null);
            JSONArray tail=recent==null?null:recent.optJSONArray("data");
            if(tail==null || !successfulEnd(tail.optJSONObject(0))) return null;
            JSONArray data=historyItems(ep,sid);
            if(data==null || data.length()==0 || !successfulEnd(data.optJSONObject(data.length()-1))
                    || !sameTurn(data,assistantId,submittedAt,prompt)) return null;
            return savedReply(data);
        } catch(Exception unavailable) {
            return null; // Optional reconciliation must never interrupt a working stream.
        }
    }

    private static boolean transportLoss(Throwable err) {
        return err instanceof java.io.EOFException || err instanceof java.net.SocketException
                || err instanceof java.net.SocketTimeoutException || err instanceof java.net.UnknownHostException;
    }

    // Only replay reads. Reposting the prompt could repeat file edits or shell commands.
    private boolean recoverReply(String sid,String assistantId,long submittedAt,String prompt,BiConsumer<String,String> event)
            throws InterruptedException {
        long began=android.os.SystemClock.elapsedRealtime();
        int misses=0;
        boolean pending=false;
        for(int i=0;ReplyState.keepRecovering(misses,android.os.SystemClock.elapsedRealtime()-began);i++) {
            if(Boolean.TRUE.equals(abortedSessions.get(sid))) return false;
            event.accept("activity",pending?"Waiting for saved reply":"Reconnecting "+(misses+1)+"/8");
            long delay=1000L<<Math.min(i,3);
            for(long left=delay;left>0;left-=500) {
                if(Boolean.TRUE.equals(abortedSessions.get(sid))) return false;
                Thread.sleep(500);
            }
            misses++;
            pending=false;
            if(Boolean.TRUE.equals(abortedSessions.get(sid))) return false;
            try {
                SessionEndpoint ep=ensureEndpoint();
                JSONArray data=historyItems(ep,sid);
                if(data==null || data.length()==0) continue;
                JSONObject end=data.optJSONObject(data.length()-1);
                if(end==null) continue;
                boolean idle="idle".equals(end.optString("type"));
                if(!sameTurn(data,assistantId,submittedAt,prompt)) continue;
                if(!idle) {
                    pending=true;
                    misses=0;
                    continue;
                }
                if(!successfulEnd(end)) return false;
                String saved=savedReply(data);
                if(saved!=null && !Boolean.TRUE.equals(abortedSessions.get(sid))) {
                    event.accept("recovered",saved);
                    return true;
                }
            } catch(Exception e) { Log.w(TAG,"History recovery unavailable",e); }
        }
        return false;
    }

    private static boolean successfulEnd(JSONObject end) {
        if(end==null || !"idle".equals(end.optString("type"))) return false;
        String result=end.optString("outcome");
        return "success".equals(result) || "succeeded".equals(result);
    }

    private static boolean sameTurn(JSONArray data,String assistantId,long submittedAt,String prompt) {
        boolean matched=false;
        for(int j=data.length()-1;j>=0;j--) {
            JSONObject row=data.optJSONObject(j);
            if(row==null) continue;
            if("assistant".equals(row.optString("type")) && !assistantId.isEmpty()
                    && assistantId.equals(row.optString("id"))) matched=true;
            if(!"user".equals(row.optString("type"))) continue;
            JSONObject time=row.optJSONObject("time");
            long created=time==null?row.optLong("created",0):time.optLong("created",0);
            return ReplyState.recoveryMatches(prompt,row.optString("text"),matched,created,submittedAt);
        }
        return false;
    }

    private String savedReply(JSONArray data) throws Exception {
        JSONArray rows=decodeHistory(data);
        for(int k=rows.length()-1;k>=0;k--) {
            JSONArray item=rows.optJSONArray(k);
            if(item==null) continue;
            if("user".equals(item.optString(0))) break;
            if("reply".equals(item.optString(0))) return rows.toString();
        }
        return null;
    }

    void abort(String sid, String dir) throws Exception {
        if (sid == null || sid.trim().isEmpty()) return;
        String cleanSid = sid.trim();
        abortedSessions.put(cleanSid, Boolean.TRUE);
        closeStream(cleanSid);
        SessionEndpoint ep = readStoredEndpoint(app);
        if (ep != null) {
            requestJson(ep, "POST", "/api/session/" + cleanSid + "/interrupt", new JSONObject());
        }
    }

    private void closeStream(String sid) {
        HttpURLConnection conn = activeStreams.remove(sid);
        if (conn != null) {
            try { conn.disconnect(); } catch (Exception ignored) {}
        }
    }

    private void streamEvents(
            SessionEndpoint ep,
            String targetSid,
            CountDownLatch connectedLatch,
            CountDownLatch doneLatch,
            BiConsumer<String, String> event,
            AtomicReference<Throwable> streamError, AtomicReference<String> assistantId,
            java.util.concurrent.atomic.AtomicLong lastSessionEvent) {
        HttpURLConnection conn = null;
        Map<String, StringBuilder> textBuffers = new java.util.LinkedHashMap<>();
        Map<String, String> lastFlushedByMsg = new HashMap<>();
        Map<String, StringBuilder> reasoningBuffers = new HashMap<>();
        Map<String, Long> reasoningStarts = new HashMap<>();
        Map<String, ToolRun> tools = new HashMap<>();
        boolean sawAnswer = false;
        boolean finished = false;
        long lastUpdate = 0, lastPaint = 0;
        ChatHealth.Events events=new ChatHealth.Events();
        ChatHealth.Events endings=new ChatHealth.Events();
        try {
            URL url = new URL(ep.baseUrl + "api/event");
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(0);
            conn.setRequestProperty("Accept", "text/event-stream");
            applyAuth(conn, ep.password);
            activeStreams.put(targetSid, conn);

            int code = conn.getResponseCode();
            if (code >= 400) {
                throw new IOException("OpenCode event stream failed (" + code + ")");
            }
            connectedLatch.countDown();

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (Boolean.TRUE.equals(abortedSessions.get(targetSid))) break;
                    if (!line.startsWith("data:")) continue;
                    String jsonText = line.substring(5).trim();
                    if (jsonText.isEmpty()) continue;

                    JSONObject evt;
                    try { evt = new JSONObject(jsonText); }
                    catch (Exception ignored) { continue; }

                    String type = evt.optString("type", "");
                    if(!evt.isNull("id") && !events.accept(evt.optString("id"))) continue;
                    if ("server.connected".equals(type)) {
                        connectedLatch.countDown();
                        continue;
                    }
                    JSONObject data = evt.optJSONObject("data");
                    if (data == null || !targetSid.equals(data.optString("sessionID", ""))) {
                        continue;
                    }

                    lastSessionEvent.set(android.os.SystemClock.elapsedRealtime());
                    if (!data.isNull("assistantMessageID"))
                        assistantId.set(data.optString("assistantMessageID",""));
                    long now = android.os.SystemClock.elapsedRealtime();
                    if (now - lastUpdate >= 500 && ("session.reasoning.delta".equals(type)
                            || "session.text.delta".equals(type))) {
                        event.accept("activity", "session.text.delta".equals(type) ? "Writing" : "Thinking");
                        lastUpdate = now;
                    }
                    if("permission.asked".equals(type)||"permission.replied".equals(type)){
                        event.accept(type,data.toString());
                        continue;
                    }
                    if ("session.step.started".equals(type)) {
                        String responding=ReplyFooter.model(data);
                        if(!responding.isEmpty()) event.accept("response_model",responding);
                    } else if ("session.reasoning.delta".equals(type)) {
                        // Reasoning may interleave with deltas of the same unfinished text part.
                        String key = data.optString("assistantMessageID", "") + ":r:" + data.optInt("ordinal", 0);
                        String delta = data.optString("delta", "");
                        reasoningStarts.putIfAbsent(key, System.currentTimeMillis());
                        if (!delta.isEmpty()) {
                            reasoningBuffers.computeIfAbsent(key, k -> new StringBuilder()).append(delta);
                        }
                    } else if ("session.reasoning.ended".equals(type)) {
                        String key = data.optString("assistantMessageID", "") + ":r:" + data.optInt("ordinal", 0);
                        StringBuilder rb = reasoningBuffers.remove(key);
                        Long started = reasoningStarts.remove(key);
                        String rText = (rb != null && rb.length() > 0)
                                ? rb.toString() : data.optString("text", "");
                        rText = rText.trim();
                        if (!rText.isEmpty()) {
                            JSONObject rJson = new JSONObject();
                            rJson.put("id", key);
                            rJson.put("text", rText);
                            if (started != null) {
                                rJson.put("startMs",started);
                                long dur = System.currentTimeMillis() - started;
                                if (dur > 0) rJson.put("durationMs", dur);
                            }
                            event.accept("thought", rJson.toString());
                        }
                    } else if ("session.text.delta".equals(type)) {
                        String msgId = data.optString("assistantMessageID", "");
                        String delta = data.optString("delta", "");
                        if (!delta.isEmpty()) {
                            StringBuilder buffer=textBuffers.computeIfAbsent(msgId,k->new StringBuilder());
                            buffer.append(delta);
                            if (buffer.length()>3 && now-lastPaint>=ChatHealth.paintDelay(SessionService.chatVisible,buffer.length())) {
                                event.accept("stream", buffer.toString());
                                lastPaint=now;
                            }
                        }
                    } else if ("session.text.ended".equals(type)) {
                        String msgId = data.optString("assistantMessageID", "");
                        StringBuilder sb = textBuffers.remove(msgId);
                        String flushed = lastFlushedByMsg.remove(msgId);
                        String text = ReplyState.finalText(sb == null ? "" : sb.toString(),
                                data.isNull("text") ? "" : data.optString("text", ""));
                        if (sb == null && flushed != null && !flushed.isEmpty()) {
                            if (text.equals(flushed)) text = "";
                            else if (text.startsWith(flushed)) text = text.substring(flushed.length()).trim();
                        }
                        String part=data.optString("partID","");
                        String endKey = part.isEmpty()
                                ? (msgId.isEmpty() ? "" : msgId + ":t:" + Integer.toHexString(text.hashCode()))
                                : (msgId + "/" + part);
                        if (!text.isEmpty() && endings.accept(endKey)) {
                            event.accept("reply", text);
                            sawAnswer = true;
                        }
                    } else if ("session.tool.input.started".equals(type)) {
                        sawAnswer |= flushPendingText(textBuffers, lastFlushedByMsg, event);
                        String tid = data.optString("id", "");
                        String name = data.optString("name", "tool");
                        ToolRun tr = new ToolRun(tid, name);
                        tools.put(tid, tr);
                        event.accept("tool_card", tr.toCardJson(0));
                    } else if ("session.tool.called".equals(type)) {
                        sawAnswer |= flushPendingText(textBuffers, lastFlushedByMsg, event);
                        String tid = data.optString("id", "");
                        ToolRun tr = tools.computeIfAbsent(tid, k -> new ToolRun(tid, data.optString("name","tool")));
                        JSONObject inp = data.optJSONObject("input");
                        if (inp != null) tr.input = inp;
                        event.accept("tool_card", tr.toCardJson(0));
                    } else if ("session.tool.success".equals(type) || "session.tool.failed".equals(type)) {
                        String tid = data.optString("id", "");
                        ToolRun tr = tools.computeIfAbsent(tid, k -> new ToolRun(tid, data.optString("name","tool")));
                        tr.status = "session.tool.success".equals(type) ? "ok" : "error";
                        StringBuilder outText = new StringBuilder();
                        JSONArray contents = data.optJSONArray("content");
                        if (contents != null) {
                            for (int i = 0; i < contents.length(); i++) {
                                JSONObject item = contents.optJSONObject(i);
                                if (item != null && "text".equals(item.optString("type"))) {
                                    String t = item.optString("text", "");
                                    if (!t.isEmpty()) {
                                        if (outText.length() > 0) outText.append('\n');
                                        outText.append(t);
                                    }
                                }
                            }
                        }
                        JSONObject err = data.optJSONObject("error");
                        if (err != null) {
                            String em = extractErrorText(err);
                            if (!em.isEmpty()) {
                                if (outText.length() > 0) outText.append('\n');
                                outText.append(em);
                            }
                        }
                        tr.output = outText.toString();
                        JSONObject meta = data.optJSONObject("metadata");
                        if (meta != null && meta.has("exit")) {
                            tr.exitCode = meta.optInt("exit");
                        }
                        event.accept("tool_card", tr.toCardJson(System.currentTimeMillis()));
                    } else if ("session.execution.failed".equals(type)) {
                        sawAnswer |= flushPendingText(textBuffers, lastFlushedByMsg, event);
                        JSONObject err = data.optJSONObject("error");
                        String msg = extractErrorText(err);
                        streamError.set(new IOException(msg.isEmpty() ? "OpenCode execution failed." : msg));
                        break;
                    } else if ("session.renamed".equals(type)) {
                        String newTitle = data.optString("title", "").trim();
                        if (!newTitle.isEmpty()) event.accept("title", newTitle);
                    } else if ("session.execution.interrupted".equals(type)) {
                        throw new IOException("OpenCode interrupted this turn.");
                    } else if ("session.step.ended".equals(type)) {
                        sawAnswer |= flushPendingText(textBuffers, lastFlushedByMsg, event);
                        JSONObject usage=data.optJSONObject("tokens");
                        if(usage==null) usage=data.optJSONObject("usage");
                        if(usage!=null) event.accept("usage",usage.toString());
                        String finish = data.optString("finish", "");
                        String problem = ReplyState.finishError(finish);
                        if (problem != null) throw new IOException(problem);
                        if ("stop".equals(finish) && sawAnswer) {
                            finished = true;
                            break;
                        }
                    } else if ("session.execution.succeeded".equals(type) || "session.idle".equals(type)) {
                        sawAnswer |= flushPendingText(textBuffers, lastFlushedByMsg, event);
                        if ("session.execution.succeeded".equals(type) || sawAnswer) {
                            if (!sawAnswer) throw new IOException("OpenCode ended without a text reply.");
                            finished = true;
                            break;
                        }
                    }
                }
            }
            if (!finished && streamError.get() == null) {
                throw new java.io.EOFException("OpenCode stream disconnected before completion. Reopen the session to check.");
            }
        } catch (Exception e) {
            if (!Boolean.TRUE.equals(abortedSessions.get(targetSid))) {
                flushPendingText(textBuffers, lastFlushedByMsg, event);
                Log.w(TAG, "streamEvents", e);
                streamError.compareAndSet(null, e);
            }
        } finally {
            connectedLatch.countDown();
            doneLatch.countDown();
            if (conn != null) activeStreams.remove(targetSid, conn);
            if (conn != null) {
                try { conn.disconnect(); } catch (Exception ignored) {}
            }
        }
    }

    private static boolean flushPendingText(
            Map<String, StringBuilder> buffers,
            Map<String, String> lastFlushed,
            BiConsumer<String, String> event) {
        if (buffers.isEmpty()) return false;
        boolean emitted = false;
        for (Map.Entry<String, StringBuilder> entry : buffers.entrySet()) {
            StringBuilder sb = entry.getValue();
            if (sb.length() > 0) {
                String text = sb.toString();
                lastFlushed.put(entry.getKey(), text);
                event.accept("reply", text);
                emitted = true;
            }
        }
        buffers.clear();
        return emitted;
    }

    private static String extractErrorText(JSONObject err) {
        if (err == null) return "";
        String msg = err.optString("message", "").trim();
        JSONObject resp = err.optJSONObject("response");
        String body = resp == null ? "" : resp.optString("body", "").trim();
        if (!body.isEmpty() && !msg.contains(body)) {
            if (msg.isEmpty()) return body;
            return msg + "\n" + body;
        }
        return msg;
    }

    private static boolean isQuotaMessage(String msg) {
        return EgressManager.isQuotaText(msg);
    }

    private JSONObject buildFileAttachment(String guestPath) throws Exception {
        JSONObject item = new JSONObject();
        File f = resolveGuestFile(app, guestPath);
        String name = f != null ? f.getName() : new File(guestPath).getName();
        item.put("name", name);
        String mime = guessImageMime(name);
        if (mime != null && f != null && f.isFile() && f.length() > 0 && f.length() <= MAX_INLINE_IMAGE_BYTES) {
            byte[] data = readFileBytes(f, MAX_INLINE_IMAGE_BYTES);
            item.put("uri", "data:" + mime + ";base64," + Base64.encodeToString(data, Base64.NO_WRAP));
        } else {
            item.put("uri", "file://" + guestPath);
        }
        return item;
    }

    private static String guessImageMime(String name) {
        if (name == null) return null;
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        return null;
    }

    private static JSONObject parseModelRef(String spec) throws Exception {
        if (spec == null || spec.isEmpty()) return null;
        String variant = null;
        int hash = spec.indexOf('#');
        if (hash > 0) {
            variant = spec.substring(hash + 1).trim();
            spec = spec.substring(0, hash).trim();
        }
        int slash = spec.indexOf('/');
        if (slash <= 0 || slash >= spec.length() - 1) return null;
        JSONObject ref = new JSONObject();
        ref.put("providerID", spec.substring(0, slash));
        ref.put("id", spec.substring(slash + 1));
        if (variant != null && !variant.isEmpty()) ref.put("variant", variant);
        return ref;
    }

    private JSONObject requestJson(SessionEndpoint ep, String method, String path, JSONObject body)
            throws Exception {
        String cleanPath = path.startsWith("/") ? path.substring(1) : path;
        HttpURLConnection conn = (HttpURLConnection) new URL(ep.baseUrl + cleanPath).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(5000);
        boolean discovery=cleanPath.equals("api/info") || cleanPath.startsWith("api/model");
        boolean check=cleanPath.equals("api/session/active") || cleanPath.endsWith("?order=desc&limit=1");
        conn.setReadTimeout(check ? 2500 : discovery ? 4000 : 25000);
        applyAuth(conn, ep.password);
        conn.setRequestProperty("Accept", "application/json");
        if (body != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
        }
        try {
            int code = conn.getResponseCode();
            InputStream stream = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String respText = stream == null ? "" : readText(stream);
            if (code >= 400) {
                throw new IOException(formatHttpError(code, respText));
            }
            if (respText.trim().isEmpty()) return null;
            return new JSONObject(respText);
        } finally {
            conn.disconnect();
        }
    }

    private static String formatHttpError(int code, String respText) {
        if (respText != null && !respText.trim().isEmpty()) {
            try {
                JSONObject o = new JSONObject(respText);
                String msg = o.optString("message", o.optString("error", "")).trim();
                if (!msg.isEmpty()) return "HTTP " + code + ": " + msg;
            } catch (Exception ignored) {}
            return "HTTP " + code + ": " + respText.trim();
        }
        return "HTTP " + code;
    }

    static boolean isStoredEndpointHealthy(Context ctx) {
        SessionEndpoint ep = readStoredEndpoint(ctx);
        return checkEndpointHealthy(ep);
    }

    /** Triggers OpenCode's in-process config/instructions reload (~100ms) without restarting proot. */
    static boolean reloadStoredEndpoint(Context ctx) {
        SessionEndpoint ep = readStoredEndpoint(ctx);
        if (ep == null) return false;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(ep.baseUrl + "api/location/reload").openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(1500);
            conn.setReadTimeout(8000);
            conn.setFixedLengthStreamingMode(0);
            conn.setDoOutput(true);
            applyAuth(conn, ep.password);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return false;
            String ct = conn.getContentType();
            return ct == null || !ct.toLowerCase(Locale.ROOT).contains("text/html");
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static boolean isStoredEndpointReachable(Context ctx) {
        SessionEndpoint ep = readStoredEndpoint(ctx);
        return ep != null && isPortReachable(ep.baseUrl);
    }

    private boolean isServerHealthy(SessionEndpoint ep) {
        return checkEndpointHealthy(ep);
    }

    private static boolean checkEndpointHealthy(SessionEndpoint ep) {
        return checkEndpointHealthy(ep,1500,2000);
    }

    private static boolean checkEndpointHealthy(SessionEndpoint ep,int connectMs,int readMs) {
        if (ep == null) return false;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(ep.baseUrl + "api/info").openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            applyAuth(conn, ep.password);
            if(conn.getResponseCode()!=200) return false;
            // Use the authenticated health response for the header instead of a second GET.
            if(readMs>=2000) {
                try(InputStream stream=conn.getInputStream()) {
                    ep.version=new JSONObject(readText(stream)).optString("version","");
                } catch(Exception ignored) { /* A version string is optional. */ }
            }
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static void applyAuth(HttpURLConnection conn, String password) {
        if (password == null || password.isEmpty()) return;
        String token = Base64.encodeToString(("opencode:" + password).getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        conn.setRequestProperty("Authorization", "Basic " + token);
    }

    private static boolean isPortReachable(String baseUrl) {
        try {
            URL u = new URL(baseUrl);
            int port = u.getPort();
            if (port <= 0) return false;
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress("127.0.0.1", port), 1200);
                return true;
            }
        } catch (Exception e) {
            return false;
        }
    }

    private static String runGuestCommand(Context ctx, int timeoutSec, String... args) throws Exception {
        if(args.length==3 && "service".equals(args[1]) && "start".equals(args[2])) {
            return ServiceLaunch.await(()->runGuestProcess(ctx,timeoutSec,args),
                    ()->checkEndpointHealthy(readStoredEndpoint(ctx),200,300));
        }
        return runGuestProcess(ctx,timeoutSec,args);
    }

    private static String runGuestProcess(Context ctx, int timeoutSec, String... args) throws Exception {
        File tmpDir = new File(ctx.getFilesDir(), "tmp");
        Rootfs.mkdirs(tmpDir);
        File out = File.createTempFile("oc-bridge-", ".txt", tmpDir);
        Process process = null;
        try {
            List<String> cmd = OpenCodePatch.prootPrefix(ctx);
            ProjectStorage.addMounts(ctx, cmd);
            cmd.addAll(Arrays.asList(
                    "/usr/bin/env", "-i",
                    "HOME=/root",
                    "PATH=/root/.opencode/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                    "LANG=C.UTF-8",
                    "TMPDIR=/tmp",
                    "TERM=dumb"));
            ProjectStorage.addEnvVars(ctx, cmd);
            cmd.addAll(EgressManager.proxyEnv(ctx));
            cmd.addAll(Arrays.asList(args));
            ProcessBuilder pb = OpenCodePatch.guestBuilder(ctx, cmd);
            pb.redirectErrorStream(true);
            pb.redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")));
            pb.redirectOutput(ProcessBuilder.Redirect.to(out));
            process = pb.start();
            try { process.getOutputStream().close(); } catch (IOException ignored) {}
            if (!process.waitFor(timeoutSec, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
            byte[] buf = new byte[(int) Math.min(out.length(), 16 * 1024)];
            try (FileInputStream in = new FileInputStream(out)) {
                int n = in.read(buf);
                return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
            }
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            out.delete();
        }
    }

    /** Resolves `/shared/...`, `/root/...`, or `/tmp/...` to a host File inside the app sandbox, or null. */
    static File resolveGuestFile(Context ctx, String guestPath) {
        if (ctx == null || guestPath == null || !guestPath.startsWith("/")) return null;
        File base;
        String rel;
        if (guestPath.startsWith("/shared/")) {
            base = new File(ctx.getFilesDir(), "shared");
            rel = guestPath.substring("/shared/".length());
        } else if (guestPath.startsWith("/tmp/")) {
            base = new File(ctx.getFilesDir(), "tmp");
            rel = guestPath.substring("/tmp/".length());
        } else if (guestPath.startsWith(OutputFolder.GUEST+"/")) {
            base=ProjectStorage.output(ctx);
            if(base==null) return null;
            try { return OutputFolder.resolve(base,guestPath); }
            catch (IOException | SecurityException invalid) { return null; }
        } else if (guestPath.startsWith("/mnt/android-projects/")) {
            File proj = ProjectStorage.projects(ctx);
            if (proj == null) return null;
            base = proj;
            rel = guestPath.substring("/mnt/android-projects/".length());
        } else {
            base = new File(ctx.getFilesDir(), "rootfs");
            rel = guestPath.substring(1);
        }
        try {
            String canonicalBase = base.getCanonicalPath();
            File candidate = new File(base, rel);
            String canonicalTarget = candidate.getCanonicalPath();
            if (!canonicalTarget.equals(canonicalBase)
                    && !canonicalTarget.startsWith(canonicalBase + File.separator)) {
                return null;
            }
            return candidate;
        } catch (IOException e) {
            return null;
        }
    }

    /** Imports an image URI from clipboard if one is present; returns guest path `/shared/inbox/...` or null. */
    static String importImageClip(Context ctx) throws IOException {
        ClipboardManager cm = ctx.getSystemService(ClipboardManager.class);
        if (cm == null || !cm.hasPrimaryClip()) return null;
        ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return null;
        ContentResolver cr = ctx.getContentResolver();
        for (int i = 0; i < clip.getItemCount(); i++) {
            Uri uri = clip.getItemAt(i).getUri();
            if (uri == null) continue;
            String mime = cr.getType(uri);
            boolean looksImage = (mime != null && mime.toLowerCase(Locale.ROOT).startsWith("image/"))
                    || (clip.getDescription() != null && clip.getDescription().hasMimeType("image/*"));
            if (looksImage) {
                return importImageUri(ctx, uri);
            }
        }
        return null;
    }

    /** Copies an Android content/file image URI into `/shared/inbox/` and returns its Alpine guest path. */
    static String importImageUri(Context ctx, Uri uri) throws IOException {
        if (uri == null) throw new IOException("Empty URI");
        ContentResolver cr = ctx.getContentResolver();
        String mime = cr.getType(uri);
        String nameHint = queryDisplayName(cr, uri);
        String ext = extensionFor(mime, nameHint);

        File inbox = new File(ctx.getFilesDir(), "shared/inbox");
        Rootfs.mkdirs(inbox);
        String stamp = String.valueOf(System.currentTimeMillis());
        String base = sanitizeStem(nameHint);
        String fileName = (base.isEmpty() ? "img" : base) + "-" + stamp.substring(Math.max(0, stamp.length() - 6)) + ext;
        File outFile = new File(inbox, fileName);

        try (InputStream in = cr.openInputStream(uri)) {
            if (in == null) throw new IOException("Cannot open image stream");
            byte[] buf = new byte[16384];
            long total = 0;
            try (FileOutputStream out = new FileOutputStream(outFile)) {
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_IMPORT_BYTES) {
                        outFile.delete();
                        throw new IOException("Image exceeds 25 MB limit");
                    }
                    out.write(buf, 0, n);
                }
            }
        }
        return "/shared/inbox/" + fileName;
    }

    private static String queryDisplayName(ContentResolver cr, Uri uri) {
        if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getLastPathSegment() != null) {
            return uri.getLastPathSegment();
        }
        try (Cursor c = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String v = c.getString(0);
                if (v != null && !v.trim().isEmpty()) return v.trim();
            }
        } catch (Exception ignored) {}
        String seg = uri.getLastPathSegment();
        return seg == null ? "" : seg;
    }

    private static String extensionFor(String mime, String name) {
        if (mime != null) {
            String m = mime.toLowerCase(Locale.ROOT);
            if (m.contains("png")) return ".png";
            if (m.contains("webp")) return ".webp";
            if (m.contains("gif")) return ".gif";
            if (m.contains("jpeg") || m.contains("jpg")) return ".jpg";
        }
        if (name != null) {
            String n = name.toLowerCase(Locale.ROOT);
            for (String e : new String[]{".png", ".jpg", ".jpeg", ".webp", ".gif"}) {
                if (n.endsWith(e)) return e;
            }
        }
        return ".png";
    }

    private static String sanitizeStem(String name) {
        if (name == null || name.isEmpty()) return "";
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        String clean = name.replaceAll("[^A-Za-z0-9_-]+", "-").replaceAll("^-+|-+$", "");
        if (clean.length() > 28) clean = clean.substring(0, 28);
        return clean;
    }

    private static byte[] readFileBytes(File f, int max) throws IOException {
        try (FileInputStream in = new FileInputStream(f);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > max) throw new IOException("File too large");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private static String readText(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String shQuote(String s) {
        return "'" + s.replace("'", "'\"'\"'") + "'";
    }
}
