package dev.aiwolfie.alpineterm;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Applies the Wazi-style OpenCode patch to a user-installed OpenCode inside Alpine Terminal:
 * Auto JB instruction injection, loopback egress gateway + proxy pool rotation, and free-usage
 * reset. Everything is applied on demand from Terminal settings after OpenCode is installed.
 */
final class OpenCodePatch {
    static final String PREFS = "opencode_patch";
    static final Object CONFIG_LOCK = new Object();
    private static final Object SERVICE_LOCK = new Object();
    private static final Object UPGRADE_LOCK = new Object();
    private static final String TAG = "AlpinePatch";
    private static final String KEY_APPLIED = "applied";
    private static final String KEY_APPLIED_BINARY = "applied_binary";
    private static final String KEY_LAST_APPLY = "last_apply";
    private static final String KEY_APP_STAMP = "app_update_stamp";
    private static volatile boolean upgradeChecked = false;
    private static volatile boolean bgUpgradeSyncPending = false;

    private static final String[] CANDIDATES = {
            "/root/.opencode/bin/opencode",
            "/usr/local/bin/opencode",
            "/usr/bin/opencode",
            "/bin/opencode",
            "/root/.local/bin/opencode"
    };

    interface Listener {
        void onProgress(String message);
        void onDone(boolean ok, String message);
    }

    private static final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "alpine-opencode-patch");
        t.setDaemon(true);
        return t;
    });
    private static final ExecutorService serviceWorker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "alpine-opencode-svc-refresh");
        t.setDaemon(true);
        return t;
    });
    private static final AtomicBoolean applying = new AtomicBoolean(false);
    private static final AtomicBoolean serviceRefreshPending = new AtomicBoolean(false);
    private static volatile boolean serviceConfigDirty = false;
    private static volatile boolean forceServiceRestart = false;
    private static volatile String lastServiceSync = "idle";

    static void markServiceConfigDirty() {
        serviceConfigDirty = true;
        lastServiceSync = "pending reload";
    }

    static boolean isServiceConfigDirty() {
        return serviceConfigDirty || serviceRefreshPending.get();
    }

    static String serviceSyncStatus() {
        return lastServiceSync;
    }

    private OpenCodePatch() {}

    static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Returns the guest path of the installed OpenCode binary, or null when it is not installed. */
    static String guestBinary(Context context) {
        File root = new File(context.getFilesDir(), "rootfs");
        for (String guest : CANDIDATES) {
            File file = new File(root, guest.substring(1));
            if (file.exists() || Files.isSymbolicLink(file.toPath())) return guest;
        }
        return null;
    }

    static boolean isInstalled(Context context) {
        return guestBinary(context) != null;
    }

    static boolean isApplied(Context context) {
        return prefs(context).getBoolean(KEY_APPLIED, false) && guestBinary(context) != null;
    }

    static String statusSummary(Context context) {
        String binary = guestBinary(context);
        StringBuilder sb = new StringBuilder();
        if (binary == null) {
            sb.append("OpenCode: not detected.\nInstall it in a shell first (for example run install-opencode), then apply the patch.");
        } else {
            sb.append("OpenCode: ").append(binary);
            if (isApplied(context)) sb.append("\nPatch: applied");
            else sb.append("\nPatch: not applied");
        }
        return sb.toString();
    }

    static List<String> prootPrefix(Context context) throws IOException {
        File files = context.getFilesDir();
        File rootfs = new File(files, "rootfs");
        File tmp = new File(files, "tmp");
        File prootTmp = new File(files, "proot");
        File shared = new File(files, "shared");
        File online = new File(files, "online-v192");
        Rootfs.mkdirs(tmp);
        Rootfs.mkdirs(prootTmp);
        Rootfs.mkdirs(shared);
        Rootfs.mkdirs(online);
        String libDir = context.getApplicationInfo().nativeLibraryDir;
        boolean legacy = android.system.Os.uname().release.startsWith("4.14.");
        String proot = libDir + (legacy ? "/libproot414.so" : "/libproot.so");
        if (!new File(proot).canExecute()) throw new IOException("Missing proot runtime: " + proot);
        if (!new File(libDir, "libloader.so").exists())
            throw new IOException("Missing proot loader in " + libDir);
        List<String> prefix=new ArrayList<>(Arrays.asList(
                proot,
                "-0",
                "-r", rootfs.getAbsolutePath(),
                "-w", "/root",
                "-b", "/dev",
                "-b", "/proc",
                "-b", "/sys",
                "-b", tmp.getAbsolutePath() + ":/tmp",
                "-b", shared.getAbsolutePath() + ":/shared",
                "-b", online.getAbsolutePath() + ":/opt/alpine-online"));
        OutputFolder.bind(ProjectStorage.output(context),prefix);
        return prefix;
    }

    static ProcessBuilder guestBuilder(Context context, List<String> command) {
        File prootTmp = new File(context.getFilesDir(), "proot");
        String libDir = context.getApplicationInfo().nativeLibraryDir;
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(context.getFilesDir());
        builder.environment().clear();
        builder.environment().put("PATH", "/system/bin:/system/xbin:/vendor/bin");
        builder.environment().put("PROOT_TMP_DIR", prootTmp.getAbsolutePath());
        builder.environment().put("TMPDIR", prootTmp.getAbsolutePath());
        builder.environment().put("LD_LIBRARY_PATH", libDir);
        builder.environment().put("PROOT_LOADER", libDir + "/libloader.so");
        return builder;
    }

    /** Reads `opencode --version` through proot. Call from a background thread. */
    static String version(Context context) {
        String binary = guestBinary(context);
        if (binary == null) return "";
        File out = new File(context.getFilesDir(), "tmp/opencode-version.txt");
        Process process = null;
        try {
            Rootfs.mkdirs(out.getParentFile());
            List<String> cmd = prootPrefix(context);
            cmd.addAll(Arrays.asList(
                    "/usr/bin/env", "-i",
                    "HOME=/root",
                    "PATH=/root/.opencode/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                    "LANG=C.UTF-8",
                    "TMPDIR=/tmp",
                    "TERM=dumb",
                    binary, "--version"));
            ProcessBuilder pb = guestBuilder(context, cmd);
            pb.redirectErrorStream(true);
            pb.redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")));
            pb.redirectOutput(ProcessBuilder.Redirect.to(out));
            process = pb.start();
            try { process.getOutputStream().close(); } catch (IOException ignored) {}
            if (!process.waitFor(8, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return "";
            }
            if (process.exitValue() != 0) return "";
            String text = readText(out, 256).trim();
            int line = text.indexOf('\n');
            if (line >= 0) text = text.substring(0, line).trim();
            return text;
        } catch (Exception e) {
            Log.w(TAG, "version", e);
            return "";
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
    }

    static void apply(Context context, Listener listener) {
        if (!applying.compareAndSet(false, true)) {
            listener.onDone(false, "Patch is already running.");
            return;
        }
        final Context app = context.getApplicationContext();
        worker.execute(() -> {
            String finalMessage;
            boolean success = false;
            try {
                String binary = guestBinary(app);
                if (binary == null) {
                    finalMessage = "OpenCode is not installed in Alpine yet. Run install-opencode in a shell, then tap Apply patch.";
                    listener.onDone(false, finalMessage);
                    return;
                }
                listener.onProgress("Starting egress gateway…");
                EgressManager egress = EgressManager.get(app);
                egress.prepare();
                egress.writeProfile(app);

                JailbreakManager jb = JailbreakManager.get(app);
                jb.enableDefaultIfUnset();
                jb.syncModelFromHistoryIfAuto();
                listener.onProgress("Syncing jailbreak prompts…");
                boolean synced = jb.syncMissingBlocking(new JailbreakManager.Listener() {
                    @Override public void onProgress(String message) {
                        listener.onProgress(message);
                    }
                    @Override public void onDone(boolean ok, String message) {}
                });
                listener.onProgress("Writing OpenCode config and profile hook…");
                String applyError = jb.applyActive(false, true);
                if (applyError != null) {
                    finalMessage = "Patch failed: " + applyError;
                    prefs(app).edit().putString(KEY_LAST_APPLY, finalMessage).apply();
                    listener.onDone(false, finalMessage);
                    return;
                }
                AlpineMcpServer mcp = AlpineMcpServer.get(app);
                if (mcp.enabled()) listener.onProgress("Starting built-in MCP server…");
                String mcpError = mcp.syncConfig(app);
                if (mcpError != null) {
                    finalMessage = "Patch failed: " + mcpError;
                    prefs(app).edit().putString(KEY_LAST_APPLY, finalMessage).apply();
                    listener.onDone(false, finalMessage);
                    return;
                }
                flushServiceRefreshIfDirty(app);
                if (jb.autoJb() && !jb.injectionActive()) {
                    finalMessage = "Patch incomplete: the jailbreak prompt for " + jb.selectedModel()
                            + " could not be fetched. Check the connection and tap Apply patch again.";
                    prefs(app).edit().putString(KEY_LAST_APPLY, finalMessage).apply();
                    listener.onDone(false, finalMessage);
                    return;
                }
                String[] mapped = jb.mappedPrompt(jb.selectedModel());
                String cacheLine = "Prompts cached " + jb.cachedCount();
                String message = "Patch applied to " + binary + ".\n"
                        + (jb.autoJb()
                        ? "Auto JB: " + mapped[1] + " injected via instructions."
                        : "Auto JB: off.")
                        + "\n" + cacheLine + (synced ? "" : " (some downloads failed)")
                        + "\nEgress gateway: " + egress.gatewayUrl()
                        + " · " + egress.activeStatus()
                        + "\n" + mcp.statusSummary()
                        + "\nOpen a new shell (or run `. /etc/profile`) before launching opencode.";
                prefs(app).edit()
                        .putBoolean(KEY_APPLIED, true)
                        .putString(KEY_APPLIED_BINARY, binary)
                        .putString(KEY_LAST_APPLY, message)
                        .commit();
                jb.noteStatus(message);
                egress.startWatcher(app);
                success = true;
                finalMessage = message;
                listener.onDone(true, finalMessage);
            } catch (Exception e) {
                String message = "Patch failed: " + (e.getMessage() == null ? e.toString() : e.getMessage());
                prefs(app).edit().putString(KEY_LAST_APPLY, message).apply();
                Log.w(TAG, "apply", e);
                listener.onDone(false, message);
            } finally {
                applying.set(false);
            }
        });
    }

    /**
     * Writes `bytes` to a staging file and atomically replaces `target` via POSIX rename
     * so watchers like OpenCode's inotify never observe a missing config file.
     */
    static void replaceFileAtomically(File target, byte[] data) throws IOException {
        File dir = target.getParentFile();
        if (dir != null) Rootfs.mkdirs(dir);
        File partial = new File(dir, "." + target.getName() + ".partial." + Thread.currentThread().getId());
        try (FileOutputStream out = new FileOutputStream(partial)) {
            out.write(data);
        }
        if (partial.renameTo(target)) return;
        if (target.exists() && !target.delete()) {
            partial.delete();
            throw new IOException("Cannot replace " + target.getName());
        }
        if (!partial.renameTo(target)) {
            partial.delete();
            throw new IOException("Cannot write " + target.getName());
        }
    }

    /** Queues an asynchronous, coalesced restart of `opencode service` when `service.json` is active. */
    static void refreshBackgroundServiceAsync(Context ctx) {
        final Context app = ctx.getApplicationContext();
        serviceConfigDirty = true;
        if (!serviceRefreshPending.compareAndSet(false, true)) return;
        serviceWorker.execute(() -> {
            serviceRefreshPending.set(false);
            refreshBackgroundServiceIfRunning(app);
        });
    }

    /** Flushes any pending config reload onto the background OpenCode daemon synchronously. */
    static void flushServiceRefreshIfDirty(Context ctx) {
        if (!serviceConfigDirty && !serviceRefreshPending.get()) return;
        serviceRefreshPending.set(false);
        refreshBackgroundServiceIfRunning(ctx.getApplicationContext());
    }

    /** Reloads or restarts an active background `opencode service` so it picks up config/instruction changes. */
    static void refreshBackgroundServiceIfRunning(Context ctx) {
        synchronized (SERVICE_LOCK) {
            if (!serviceConfigDirty) return;
            File svcFile = new File(ctx.getFilesDir(), "rootfs/root/.local/state/opencode/service.json");
            if (!svcFile.isFile()) {
                serviceConfigDirty = false;
                forceServiceRestart = false;
                lastServiceSync = "no service";
                return;
            }
            String binary = guestBinary(ctx);
            if (binary == null) {
                serviceConfigDirty = false;
                forceServiceRestart = false;
                return;
            }
            boolean httpHealthy = OpenCodeBridge.isStoredEndpointHealthy(ctx);
            if (httpHealthy && !forceServiceRestart && OpenCodeBridge.reloadStoredEndpoint(ctx)) {
                serviceConfigDirty = false;
                lastServiceSync = "reloaded";
                Log.i(TAG, "service location.reload ok");
                return;
            }
            File out = null;
            Process process = null;
            Process rproc = null;
            Process sproc = null;
            try {
                File tmpDir = new File(ctx.getFilesDir(), "tmp");
                Rootfs.mkdirs(tmpDir);
                out = File.createTempFile("oc-svc-", ".txt", tmpDir);
                if (!httpHealthy) {
                    List<String> cmd = prootPrefix(ctx);
                    cmd.addAll(Arrays.asList(
                            "/usr/bin/env", "-i",
                            "HOME=/root",
                            "PATH=/root/.opencode/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                            "LANG=C.UTF-8",
                            "TMPDIR=/tmp",
                            "TERM=dumb",
                            binary, "service", "status"));
                    ProcessBuilder pb = guestBuilder(ctx, cmd);
                    pb.redirectErrorStream(true);
                    pb.redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")));
                    pb.redirectOutput(ProcessBuilder.Redirect.to(out));
                    process = pb.start();
                    try { process.getOutputStream().close(); } catch (IOException ignored) {}
                    if (!process.waitFor(10, TimeUnit.SECONDS)) {
                        process.destroyForcibly();
                        lastServiceSync = "status timeout";
                        return;
                    }
                    String status = readText(out, 4096).trim().toLowerCase(Locale.ROOT);
                    if (status.isEmpty() || status.contains("stopped")) {
                        if (!OpenCodeBridge.isStoredEndpointReachable(ctx)) {
                            svcFile.delete();
                            serviceConfigDirty = false;
                            lastServiceSync = "service stopped";
                            return;
                        }
                    }
                }

                List<String> stopCmd = prootPrefix(ctx);
                stopCmd.addAll(Arrays.asList(
                        "/usr/bin/env", "-i",
                        "HOME=/root",
                        "PATH=/root/.opencode/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                        "LANG=C.UTF-8",
                        "TMPDIR=/tmp",
                        "TERM=dumb",
                        binary, "service", "stop"));
                sproc = guestBuilder(ctx, stopCmd).redirectErrorStream(true)
                        .redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")))
                        .redirectOutput(ProcessBuilder.Redirect.to(out)).start();
                try { sproc.getOutputStream().close(); } catch (IOException ignored) {}
                if (!sproc.waitFor(10, TimeUnit.SECONDS)) sproc.destroyForcibly();
                long stopWaitDeadline = System.currentTimeMillis() + 3000;
                while (System.currentTimeMillis() < stopWaitDeadline && OpenCodeBridge.isStoredEndpointReachable(ctx)) {
                    try { Thread.sleep(150); } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                if (svcFile.isFile() && !OpenCodeBridge.isStoredEndpointReachable(ctx)) {
                    svcFile.delete();
                }

                List<String> startCmd = prootPrefix(ctx);
                startCmd.addAll(Arrays.asList(
                        "/usr/bin/env", "-i",
                        "HOME=/root",
                        "PATH=/root/.opencode/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                        "LANG=C.UTF-8",
                        "TMPDIR=/tmp",
                        "TERM=dumb"));
                startCmd.addAll(EgressManager.proxyEnv(ctx));
                startCmd.addAll(Arrays.asList(binary, "service", "start"));
                rproc = guestBuilder(ctx, startCmd).redirectErrorStream(true)
                        .redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")))
                        .redirectOutput(ProcessBuilder.Redirect.to(out)).start();
                try { rproc.getOutputStream().close(); } catch (IOException ignored) {}
                boolean started = rproc.waitFor(25, TimeUnit.SECONDS) && rproc.exitValue() == 0;
                String rout = readText(out, 4096).trim();
                boolean restarted = started && waitForHealthyEndpoint(ctx, 5000);
                Log.i(TAG, "service stop+start ok=" + restarted + " out=" + rout);

                serviceConfigDirty = !restarted;
                if (restarted) forceServiceRestart = false;
                lastServiceSync = restarted ? "reloaded" : "reload pending";
            } catch (Exception e) {
                Log.w(TAG, "refreshBackgroundServiceIfRunning", e);
                lastServiceSync = "reload error";
            } finally {
                if (process != null && process.isAlive()) process.destroyForcibly();
                if (rproc != null && rproc.isAlive()) rproc.destroyForcibly();
                if (sproc != null && sproc.isAlive()) sproc.destroyForcibly();
                if (out != null) out.delete();
            }
        }
    }

    private static boolean waitForHealthyEndpoint(Context ctx, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (OpenCodeBridge.isStoredEndpointHealthy(ctx)) return true;
            try { Thread.sleep(250); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return OpenCodeBridge.isStoredEndpointHealthy(ctx);
    }

    /**
     * Migrates OpenCode patch & Auto JB state after an in-place APK update so existing installs
     * preserve JB settings, drop stale `service.json` from killed pre-update daemons, and reload
     * any surviving daemon against the updated app's proxy/instructions.
     */
    static boolean migrateOnAppUpdate(Context context) {
        if (upgradeChecked) return false;
        synchronized (UPGRADE_LOCK) {
            if (upgradeChecked) return false;
            final Context app = context.getApplicationContext();
            String stamp = "";
            try {
                android.content.pm.PackageInfo pkg = app.getPackageManager()
                        .getPackageInfo(app.getPackageName(), 0);
                stamp = pkg.getLongVersionCode() + ":" + pkg.lastUpdateTime;
            } catch (Exception ignored) {}
            SharedPreferences p = prefs(app);
            String prev = p.getString(KEY_APP_STAMP, "");
            boolean updated = !stamp.isEmpty() && !stamp.equals(prev);
            if (updated) {
                String binary = guestBinary(app);
                JailbreakManager jb = JailbreakManager.get(app);
                if (binary != null) {
                    boolean hasActiveFile = jb.hasActiveFileOnDisk();
                    boolean inConfig = jb.isInConfigOnDisk();
                    boolean hadDiskPatch = hasActiveFile || inConfig || EgressManager.hasProfile(app);
                    SharedPreferences.Editor ed = p.edit();
                    if (!p.contains(KEY_APPLIED) && hadDiskPatch) {
                        ed.putBoolean(KEY_APPLIED, true);
                        ed.putString(KEY_APPLIED_BINARY, binary);
                    }
                    boolean applied = p.getBoolean(KEY_APPLIED, false) || hadDiskPatch;
                    if (JailbreakManager.shouldAutoEnableOnUpgrade(
                            p.contains("auto_jb"), applied, hasActiveFile, inConfig, jb.hasAnyCachedPrompt())) {
                        ed.putBoolean("auto_jb", true);
                    }
                    String curModel = jb.selectedModel();
                    String norm = JailbreakManager.normalizeModelId(curModel);
                    if (!norm.isEmpty() && !norm.equals(curModel)) {
                        ed.putString("jb_model", norm);
                    }
                    ed.commit();
                }
                File svcFile = new File(app.getFilesDir(), "rootfs/root/.local/state/opencode/service.json");
                if (svcFile.isFile()) {
                    if (!OpenCodeBridge.isStoredEndpointHealthy(app)) {
                        svcFile.delete();
                    } else {
                        forceServiceRestart = true;
                        markServiceConfigDirty();
                    }
                }
                p.edit().putString(KEY_APP_STAMP, stamp).commit();
                bgUpgradeSyncPending = true;
                Log.i(TAG, "Migrated OpenCodePatch state for app update: " + stamp);
            }
            upgradeChecked = true;
            return updated;
        }
    }

    /** Restores gateway routing, JB instructions, the built-in MCP server, and the log watcher on startup. */
    static void startBackground(Context context) {
        final Context app = context.getApplicationContext();
        boolean updated = migrateOnAppUpdate(app);
        if (bgUpgradeSyncPending) {
            updated = true;
            bgUpgradeSyncPending = false;
        }
        boolean installed = isInstalled(app);
        boolean applied = isApplied(app);
        JailbreakManager jb = JailbreakManager.get(app);
        boolean wantedJb = installed && (applied || jb.isConfigured() || jb.hasActiveFileOnDisk());
        boolean wantedEgress = applied
                || (installed && EgressManager.get(app).autoEgress())
                || EgressManager.get(app).warpActive()
                || !EgressManager.poolLines(app).isEmpty()
                || EgressManager.hasProfile(app);
        boolean wantedMcp = AlpineMcpServer.get(app).enabled() && installed;
        if (!wantedEgress && !wantedMcp && !wantedJb && !installed) return;
        try {
            if (wantedEgress) {
                EgressManager egress = EgressManager.get(app);
                egress.prepare();
                egress.writeProfile(app);
                egress.startWatcher(app);
            }
            if (wantedJb) {
                jb.applyActive(updated, updated);
                if (updated && jb.autoJb()) {
                    jb.syncMissingAsync();
                }
            }
            if (wantedMcp) {
                AlpineMcpServer.get(app).syncConfig(app);
            }
            if (updated) {
                flushServiceRefreshIfDirty(app);
            }
        } catch (Exception e) {
            Log.w(TAG, "startBackground", e);
        }
    }

    private static String readText(File file, int max) {
        if (!file.isFile()) return "";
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
            return "";
        }
    }
}
