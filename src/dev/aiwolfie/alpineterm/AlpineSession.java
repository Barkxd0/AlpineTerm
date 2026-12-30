package dev.aiwolfie.alpineterm;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.termux.terminal.TerminalSession;
import com.termux.terminal.TerminalSessionClient;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** One Alpine proot shell connected through the native PTY relay. */
final class AlpineSession extends TerminalSession {
    interface Listener {
        void onSessionEnded(AlpineSession session, int code);
    }

    private final android.app.Activity owner;
    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Semaphore outstanding = new Semaphore(8);
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private volatile Process process;
    private volatile DataOutputStream output;
    private volatile boolean stopped, ready;
    private volatile boolean ended;
    private volatile int columns = 80, rows = 24;

    AlpineSession(android.app.Activity context, TerminalSessionClient client, Listener listener) {
        super(client);
        owner = context;
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    String chatKey, openCodeId, projectDir;

    void start() {
        SessionService.register(this,owner);
        writer.execute(this::connect);
    }

    static synchronized File syncOnlineAssets(Context context) throws IOException {
        File online = new File(context.getFilesDir(), "online-v192");
        Rootfs.mkdirs(online);
        String[] names = context.getAssets().list("online");
        if (names == null) return online;
        String stamp = "";
        try {
            android.content.pm.PackageInfo pkg = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            stamp = pkg.getLongVersionCode() + ":" + pkg.lastUpdateTime;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {}
        File stampFile = new File(online, ".online-sync-stamp");
        boolean fresh = !stamp.isEmpty() && stampFile.isFile();
        if (fresh) {
            try {
                byte[] existing = java.nio.file.Files.readAllBytes(stampFile.toPath());
                fresh = stamp.equals(new String(existing, java.nio.charset.StandardCharsets.UTF_8));
            } catch (IOException e) {
                fresh = false;
            }
        }
        if (fresh) {
            for (String name : names) {
                if (!new File(online, name).isFile()) {
                    fresh = false;
                    break;
                }
            }
        }
        if (fresh) return online;
        for (String name : names) {
            File dest = new File(online, name);
            File stage = File.createTempFile("pkg", ".partial", online);
            try (InputStream input = context.getAssets().open("online/" + name)) {
                java.nio.file.Files.copy(input, stage.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                if (!stage.renameTo(dest)) throw new IOException("Cannot stage " + name);
            } finally {
                stage.delete();
            }
        }
        if (!stamp.isEmpty()) {
            java.nio.file.Files.write(stampFile.toPath(), stamp.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return online;
    }

    static ProcessBuilder buildProcess(Context context) throws IOException {
        File files = context.getFilesDir();
        File rootfs = new File(files, "rootfs");
        File tmp = new File(files, "tmp");
        File prootTmp = new File(files, "proot");
        File shared = new File(files, "shared");
        Rootfs.mkdirs(tmp);
        Rootfs.mkdirs(prootTmp);
        Rootfs.mkdirs(shared);

        File online = syncOnlineAssets(context);

        String libDir = context.getApplicationInfo().nativeLibraryDir;
        String helper = libDir + "/libalpterm.so";
        // On the Redmi 4.14 kernel the default tracer repeatedly restarts vfork.
        boolean legacy = android.system.Os.uname().release.startsWith("4.14.");
        String proot = libDir + (legacy ? "/libproot414.so" : "/libproot.so");
        if (!new File(helper).canExecute()) throw new IOException("Missing native helper: " + helper);
        if (!new File(proot).canExecute()) throw new IOException("Missing proot binary: " + proot);

        List<String> command = new ArrayList<>(Arrays.asList(
                helper, proot,
                "-0",
                "-r", rootfs.getAbsolutePath(),
                "-w", "/root",
                "-b", "/dev",
                "-b", "/proc",
                "-b", "/sys",
                "-b", tmp.getAbsolutePath() + ":/tmp",
                "-b", shared.getAbsolutePath() + ":/shared",
                "-b", online.getAbsolutePath() + ":/opt/alpine-online"));
        ProjectStorage.addBindings(context, command);
        command.addAll(Arrays.asList(
                "HOME=/root",
                "USER=root",
                "LOGNAME=root",
                "SHELL=/bin/sh",
                "PATH=/root/.opencode/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                "TERM=xterm-256color",
                "LANG=C.UTF-8",
                "TMPDIR=/tmp",
                "/bin/sh", "-c",
                "/bin/sh /opt/alpine-online/setup.sh || echo 'Online tools setup failed. Check available storage.'; exec /bin/sh -l"));

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(files);
        builder.redirectErrorStream(true);
        Map<String, String> env = builder.environment();
        env.clear();
        env.put("PATH", "/system/bin:/system/xbin:/vendor/bin");
        env.put("PROOT_TMP_DIR", prootTmp.getAbsolutePath());
        env.put("TMPDIR", prootTmp.getAbsolutePath());
        env.put("LD_LIBRARY_PATH", libDir);
        env.put("PROOT_LOADER", libDir + "/libloader.so");
        return builder;
    }

    // Without the host /proc mount apk uses named temporary files for database
    // updates. Android denies linking anonymous temporary files via /proc/self/fd.
    private static synchronized void prepareRuntime(ProcessBuilder shell) throws IOException {
        File bundle = new File(shell.directory(), "online-v192");
        if (new File(bundle, ".runtime-ready").isFile()) return;
        List<String> cmd = new ArrayList<>(shell.command());
        cmd.remove(0); // The one-time package operation needs no terminal relay.
        int proc = cmd.indexOf("/proc");
        cmd.subList(proc-1,proc+1).clear();
        cmd.subList(cmd.indexOf("/usr/bin/env"),cmd.size()).clear();
        Collections.addAll(cmd, "/usr/bin/env", "-i", "HOME=/root",
                "PATH=/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin",
                "/bin/sh", "/opt/alpine-online/runtime.sh");
        File log = new File(bundle, "runtime.log");
        ProcessBuilder setup = new ProcessBuilder(cmd).directory(shell.directory())
                .redirectErrorStream(true).redirectOutput(log);
        setup.environment().clear();
        setup.environment().putAll(shell.environment());
        Process installer = setup.start();
        try {
            while (true) {
                try {
                    if (installer.waitFor() != 0) android.util.Log.w("AlpineTerm","Runtime install failed: " + log);
                    break;
                } catch (InterruptedException ignored) {
                    // Complete the package transaction even if the initiating tab closes.
                }
            }
        } finally {
            installer.getOutputStream().close();
        }
    }

    private void connect() {
        try {
            ProcessBuilder pb = buildProcess(context);
            try { prepareRuntime(pb); }
            catch (IOException e) { android.util.Log.w("AlpineTerm","Runtime setup unavailable",e); }
            if (stopped) return;
            if(openCodeId!=null)OpenCodeBridge.get(context).attach(context,pb,openCodeId,projectDir);
            Process child = pb.start();
            process = child;
            output = new DataOutputStream(new BufferedOutputStream(child.getOutputStream()));
            if (stopped) {
                child.destroy();
                return;
            }
            frame(null);
            ready = true;
            new Thread(() -> read(child), "alpine-reader").start();
        } catch (Exception e) {
            android.util.Log.e("AlpineTerm", "start failed", e);
            finish(-1, "Could not start Alpine: " + e.getMessage());
        }
    }

    private synchronized void frame(byte[] data) throws IOException {
        DataOutputStream out = output;
        if (out == null || stopped) return;
        if (data == null) {
            out.writeByte('R');
            out.writeShort(rows);
            out.writeShort(columns);
        } else {
            for (int i = 0; i < data.length; i += 8192) {
                int n = Math.min(8192, data.length - i);
                out.writeByte('D');
                out.writeShort(n);
                out.write(data, i, n);
            }
        }
        out.flush();
    }

    private void enqueue(byte[] data) {
        if (stopped || ended) return;
        writer.execute(() -> {
            if (!ready || stopped) return;
            try {
                frame(data);
            } catch (IOException e) {
                Process child = process;
                if (child != null) child.destroy();
            }
        });
    }

    @Override
    public void updateSize(int cols, int lines, int w, int h) {
        super.updateSize(cols, lines, w, h);
        columns = cols;
        rows = lines;
        enqueue(null);
    }

    @Override
    public void write(byte[] bytes, int offset, int count) {
        if (ready && !stopped && count > 0)
            enqueue(Arrays.copyOfRange(bytes, offset, offset + count));
    }

    void append(byte[] data) {
        if (stopped) return;
        getEmulator().append(data, data.length);
    }

    void appendText(String text) {
        byte[] data = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        getEmulator().append(data, data.length);
    }

    private void read(Process child) {
        int code = -1;
        try (InputStream input = child.getInputStream()) {
            byte[] buffer = new byte[16384];
            int n;
            while (!stopped && (n = input.read(buffer)) >= 0) {
                outstanding.acquire();
                byte[] block = Arrays.copyOf(buffer, n);
                main.post(() -> {
                    try {
                        if (!stopped) {
                            append(block);
                            clientTextChanged();
                        }
                    } finally {
                        outstanding.release();
                    }
                });
            }
            code = child.waitFor();
            android.util.Log.i("AlpineTerm", "process exit code " + code);
        } catch (IOException | InterruptedException e) {
            android.util.Log.e("AlpineTerm", "reader failed", e);
            child.destroy();
        }
        finish(code, null);
    }

    private void clientTextChanged() {
        // TerminalSessionClient is stored privately by TerminalSession; the
        // activity calls onTextChanged which invalidates its TerminalView.
        titleChanged(null, null);
    }

    private void finish(int code, String error) {
        ready = false;
        main.post(() -> {
            if (stopped || ended) return;
            ended = true;
            SessionService.unregister(this);
            if (error != null) {
                appendText("\r\n\033[31m" + error + "\033[0m\r\n");
            }
            if (code == 159) {
                appendText("\r\n[Alpine Terminal] Startup may have been blocked (SIGSYS). Checking PRoot…\r\n");
                writer.execute(this::checkRuntime);
            }
            appendText("\r\n\033[38;5;215m[Alpine session ended (" + code
                    + "). Tap Enter to restart.]\033[0m\r\n");
            clientTextChanged();
            listener.onSessionEnded(this, code);
        });
    }

    private void checkRuntime() {
        Process test = null;
        String result;
        try {
            ProcessBuilder pb = buildProcess(context);
            String binary = pb.command().get(1);
            pb.command(binary, "--version");
            test = pb.start();
            if (test.waitFor(3, TimeUnit.SECONDS)) {
                result = "PRoot --version returned " + test.exitValue();
            } else {
                result = "PRoot version check timed out";
            }
        } catch (IOException | InterruptedException ex) {
            result = "PRoot check failed: " + ex.getMessage();
        } finally {
            if (test != null && test.isAlive()) test.destroyForcibly();
        }
        final String message = result;
        main.post(() -> {
            if (stopped) return;
            appendText(message + "\r\n");
            clientTextChanged();
        });
    }

    boolean isEnded() {
        return ended;
    }

    void close() {
        if (stopped) return;
        stopped = true;
        SessionService.unregister(this);
        outstanding.release(8);
        writer.shutdownNow();
        Process child = process;
        if (child == null) return;
        new Thread(() -> {
            try {
                synchronized (AlpineSession.this) {
                    DataOutputStream out = output;
                    if (out != null && ready) {
                        out.writeByte('K');
                        out.flush();
                    }
                    if (out != null) out.close();
                }
                if (!child.waitFor(2, TimeUnit.SECONDS)) child.destroy();
            } catch (Exception e) {
                child.destroy();
            }
        }, "alpine-close").start();
    }
}
