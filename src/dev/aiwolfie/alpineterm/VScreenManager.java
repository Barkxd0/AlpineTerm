package dev.aiwolfie.alpineterm;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.Matrix;
import android.graphics.PixelFormat;
import android.hardware.HardwareBuffer;
import android.hardware.display.DisplayManager;
import android.media.Image;
import android.media.ImageReader;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.Process;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.view.Surface;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * App-side controller for the hidden Android virtual screen ({@link VScreenService}),
 * ported from AntiGem's VScreen.
 */
@SuppressLint("NewApi")
final class VScreenManager {
    private static final String TAG = "AlpineVScreen";
    private static final String PREFS = "vscreen";
    static final int MIN_SDK = Build.VERSION_CODES.R;

    enum Size {
        LIGHT("light", 0.5f, "Light"),
        BALANCED("balanced", 0.75f, "Balanced"),
        SHARP("sharp", 1.0f, "Sharp");

        final String key;
        final float factor;
        final String label;

        Size(String key, float factor, String label) {
            this.key = key;
            this.factor = factor;
            this.label = label;
        }

        static Size of(String key) {
            if (key != null) {
                for (Size s : values()) {
                    if (s.key.equalsIgnoreCase(key)) return s;
                }
            }
            return BALANCED;
        }
    }

    enum Phase { OFF, STARTING, RUNNING }

    static final class State {
        final Phase phase;
        final int displayId;
        final int width;
        final int height;
        final int dpi;
        final int rotation;
        final boolean trusted;
        final boolean imeHidden;
        final int helperUid;
        final String message;

        State(Phase phase, int displayId, int width, int height, int dpi, int rotation,
              boolean trusted, boolean imeHidden, int helperUid, String message) {
            this.phase = phase;
            this.displayId = displayId;
            this.width = width;
            this.height = height;
            this.dpi = dpi;
            this.rotation = rotation;
            this.trusted = trusted;
            this.imeHidden = imeHidden;
            this.helperUid = helperUid;
            this.message = message;
        }

        static State off(String message) {
            return new State(Phase.OFF, -1, 0, 0, 0, 0, false, false, -1, message);
        }

        boolean running() { return phase == Phase.RUNNING; }
        int logicalWidth() { return (rotation % 2 == 1) ? height : width; }
        int logicalHeight() { return (rotation % 2 == 1) ? width : height; }
    }

    static final class Task {
        final int taskId;
        final int displayId;
        final String pkg;
        final String activity;
        final boolean visible;

        Task(int taskId, int displayId, String pkg, String activity, boolean visible) {
            this.taskId = taskId;
            this.displayId = displayId;
            this.pkg = pkg;
            this.activity = activity;
            this.visible = visible;
        }
    }

    interface FrameListener { void onFrame(); }
    interface StateListener { void onState(State state); }

    private static VScreenManager instance;

    private final Context app;
    private final Object startLock = new Object();
    private final Object frameLock = new Object();
    private final Binder appToken = new Binder();
    private final Set<Object> visiblePreviews = new CopyOnWriteArraySet<>();
    private final CopyOnWriteArraySet<FrameListener> frameListeners = new CopyOnWriteArraySet<>();
    private final CopyOnWriteArraySet<StateListener> stateListeners = new CopyOnWriteArraySet<>();
    private final ExecutorService inputExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "vscreen-input");
        t.setDaemon(true);
        return t;
    });
    private final ScheduledExecutorService idleExec = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "vscreen-idle");
        t.setDaemon(true);
        return t;
    });

    private volatile State currentState = State.off(null);
    private volatile IBinder helper;
    private volatile String pendingToken;
    private volatile CompletableFuture<IBinder> pendingFuture;
    private volatile long lastUsedAt = 0L;
    private volatile long aiUsedAt = 0L;

    private ScheduledFuture<?> idleTask;
    private DisplayManager.DisplayListener displayListener;
    private ImageReader reader;
    private HandlerThread frameThread;
    private Image latest;
    private Image previous;

    private VScreenManager(Context context) {
        this.app = context.getApplicationContext();
    }

    static synchronized VScreenManager get(Context context) {
        if (instance == null) instance = new VScreenManager(context);
        return instance;
    }

    private SharedPreferences prefs() {
        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isSupported() {
        return Build.VERSION.SDK_INT >= MIN_SDK;
    }

    boolean isEnabled() {
        return isSupported() && prefs().getBoolean("enabled", false);
    }

    void setEnabled(boolean on) {
        prefs().edit().putBoolean("enabled", on).apply();
        if (!on) new Thread(() -> stop(null), "vscreen-stop").start();
    }

    Size size() {
        return Size.of(prefs().getString("size", null));
    }

    void setSize(Size size) {
        prefs().edit().putString("size", size.key).apply();
    }

    int idleMinutes() {
        return prefs().getInt("idle_minutes", 10);
    }

    void setIdleMinutes(int minutes) {
        prefs().edit().putInt("idle_minutes", minutes).apply();
    }

    State state() {
        return currentState;
    }

    long lastUsedAt() { return lastUsedAt; }
    long aiUsedAt() { return aiUsedAt; }
    boolean previewVisible() { return !visiblePreviews.isEmpty(); }

    void markUsed(boolean ai) {
        long now = System.currentTimeMillis();
        lastUsedAt = now;
        if (ai) {
            aiUsedAt = now;
            State s = currentState;
            for (StateListener l : stateListeners) {
                try { l.onState(s); } catch (Throwable ignored) {}
            }
        }
    }

    void setPreviewVisible(Object owner, boolean visible) {
        boolean changed = visible ? visiblePreviews.add(owner) : visiblePreviews.remove(owner);
        if (changed) markUsed(false);
    }

    void addFrameListener(FrameListener l) { frameListeners.add(l); }
    void removeFrameListener(FrameListener l) { frameListeners.remove(l); }
    void addStateListener(StateListener l) { stateListeners.add(l); }
    void removeStateListener(StateListener l) { stateListeners.remove(l); }

    private void updateState(State next) {
        currentState = next;
        for (StateListener l : stateListeners) {
            try { l.onState(next); } catch (Throwable ignored) {}
        }
    }

    @SuppressWarnings("deprecation")
    int[] pixelsFor(Size size) {
        DisplayMetrics metrics = new DisplayMetrics();
        Display display = app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        display.getRealMetrics(metrics);
        int w = Math.min(metrics.widthPixels, metrics.heightPixels);
        int h = Math.max(metrics.widthPixels, metrics.heightPixels);
        int pw = Math.max(2, (Math.round(w * size.factor) / 2) * 2);
        int ph = Math.max(2, (Math.round(h * size.factor) / 2) * 2);
        int dpi = Math.max(72, Math.round(metrics.densityDpi * size.factor));
        return new int[]{pw, ph, dpi};
    }

    State ensureRunning(Size requestedSize) throws IOException {
        if (!isSupported()) throw new IOException("Virtual screen requires Android 11+ (API 30+).");
        State s = currentState;
        IBinder h = helper;
        if (s.running() && h != null && h.pingBinder()) return s;
        synchronized (startLock) {
            s = currentState;
            h = helper;
            if (s.running() && h != null && h.pingBinder()) return s;
            if (s.running()) cleanUp(null);
            try {
                return startInternal(requestedSize != null ? requestedSize : size());
            } catch (Exception e) {
                Log.w(TAG, "start failed", e);
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                cleanUp(msg);
                throw (e instanceof IOException) ? (IOException) e : new IOException(msg, e);
            }
        }
    }

    private State startInternal(Size size) throws Exception {
        updateState(new State(Phase.STARTING, -1, 0, 0, 0, 0, false, false, -1, null));
        IBinder binder = startHelper();
        helper = binder;
        binder.linkToDeath(this::onHelperDied, 0);

        int[] initOut = transactInit(binder);
        int uid = initOut[0];

        int[] px = pixelsFor(size);
        int w = px[0], h = px[1], dpi = px[2];
        Surface surface = openReader(w, h);
        int[] created = transactCreate(binder, w, h, dpi, surface);
        int displayId = created[0];
        boolean trusted = created[1] != 0;
        boolean imeHidden = created[2] != 0;

        State running = new State(Phase.RUNNING, displayId, w, h, dpi, rotationOf(displayId),
                trusted, imeHidden, uid, null);
        updateState(running);
        markUsed(false);
        watchDisplay(displayId);
        startIdleWatch();
        Log.i(TAG, "running: display " + displayId + " " + w + "x" + h + "/" + dpi + " uid=" + uid);
        return running;
    }

    void stop(String message) {
        synchronized (startLock) {
            cleanUp(message);
        }
    }

    private void cleanUp(String message) {
        IBinder b = helper;
        helper = null;
        if (idleTask != null) {
            idleTask.cancel(false);
            idleTask = null;
        }
        unwatchDisplay();
        if (b != null) {
            try { transactSimple(b, VScreenService.TRANSACTION_RELEASE); } catch (Throwable ignored) {}
            try { transactSimple(b, VScreenService.TRANSACTION_EXIT); } catch (Throwable ignored) {}
        }
        closeReader();
        updateState(State.off(message));
    }

    private void onHelperDied() {
        if (helper == null) return;
        Log.w(TAG, "helper died");
        new Thread(() -> stop("The virtual screen helper stopped (root/shell access ended)."), "vscreen-died").start();
    }

    private IBinder startHelper() throws Exception {
        String token = UUID.randomUUID().toString().replace("-", "");
        CompletableFuture<IBinder> future = new CompletableFuture<>();
        pendingToken = token;
        pendingFuture = future;
        try {
            String apk = app.getApplicationInfo().sourceDir;
            int uid = Process.myUid();
            int userId = uid / 100_000;
            String authority = VScreenBinderProvider.authority(app.getPackageName());
            String cmd = "CLASSPATH=" + shellQuote(apk)
                    + " setsid app_process /system/bin --nice-name=alpineterm_vscreen "
                    + VScreenMain.class.getName() + " "
                    + authority + " " + token + " " + userId + " " + uid
                    + " </dev/null >/dev/null 2>&1 &";

            Exception suErr = null;
            try {
                runEscalated("su", cmd);
                return future.get(15, TimeUnit.SECONDS);
            } catch (Exception e) {
                suErr = e;
            }
            String suPath = findExecutable("su");
            if (suPath != null && !"su".equals(suPath)) {
                try {
                    runEscalated(suPath, cmd);
                    return future.get(15, TimeUnit.SECONDS);
                } catch (Exception e) {
                    suErr = e;
                }
            }
            String rishPath = findExecutable("rish");
            if (rishPath != null) {
                runEscalated(rishPath, cmd);
                return future.get(15, TimeUnit.SECONDS);
            }
            String detail = suErr.getMessage() != null && !suErr.getMessage().isEmpty()
                    ? suErr.getMessage() : suErr.getClass().getSimpleName();
            throw new IOException("Needs root (su) or Shizuku (rish). Grant root to Alpine Terminal in KernelSU / Magisk / APatch, then tap Start again. ("
                    + detail + ")");
        } finally {
            pendingToken = null;
            pendingFuture = null;
        }
    }

    private static String findExecutable(String name) {
        String[] dirs = {
                "/system/bin", "/system/xbin", "/sbin", "/vendor/bin",
                "/data/local/tmp", "/data/adb/ksu/bin", "/data/adb/ap/bin",
                "/debug_ramdisk", "/su/bin"
        };
        for (String d : dirs) {
            File f = new File(d, name);
            if (f.canExecute()) return f.getAbsolutePath();
        }
        return null;
    }

    private static void runEscalated(String bin, String cmd) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(bin, "-c", cmd);
        pb.redirectErrorStream(true);
        java.lang.Process p = pb.start();
        byte[] buf = new byte[1024];
        StringBuilder out = new StringBuilder();
        try (java.io.InputStream in = p.getInputStream()) {
            int n;
            while ((n = in.read(buf)) > 0 && out.length() < 512) {
                out.append(new String(buf, 0, n));
            }
        }
        if (!p.waitFor(15, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IOException("Helper launch timed out via " + bin);
        }
        if (p.exitValue() != 0) {
            throw new IOException("Failed via " + bin + ": " + out.toString().trim());
        }
    }

    private static String shellQuote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    boolean onHelperBinder(String token, IBinder binder) {
        String expected = pendingToken;
        CompletableFuture<IBinder> future = pendingFuture;
        if (expected == null || future == null || token.isEmpty() || !expected.equals(token)) return false;
        pendingToken = null;
        pendingFuture = null;
        return future.complete(binder);
    }

    private void startIdleWatch() {
        if (idleTask != null) idleTask.cancel(false);
        idleTask = idleExec.scheduleWithFixedDelay(() -> {
            try {
                int minutes = idleMinutes();
                if (minutes <= 0 || previewVisible() || !currentState.running()) return;
                if (System.currentTimeMillis() - lastUsedAt > minutes * 60_000L) {
                    stop("Stopped after " + minutes + " minutes without use.");
                }
            } catch (Throwable ignored) {}
        }, 30, 30, TimeUnit.SECONDS);
    }

    private int rotationOf(int displayId) {
        Display d = app.getSystemService(DisplayManager.class).getDisplay(displayId);
        return d != null ? d.getRotation() : 0;
    }

    private void watchDisplay(int displayId) {
        DisplayManager dm = app.getSystemService(DisplayManager.class);
        displayListener = new DisplayManager.DisplayListener() {
            @Override public void onDisplayAdded(int id) {}
            @Override public void onDisplayRemoved(int id) {
                if (id == displayId && currentState.displayId == id) {
                    new Thread(() -> stop("The virtual screen was removed by Android."), "vscreen-rm").start();
                }
            }
            @Override public void onDisplayChanged(int id) {
                if (id != displayId) return;
                int r = rotationOf(id);
                State s = currentState;
                if (s.displayId == id && s.rotation != r) {
                    updateState(new State(s.phase, s.displayId, s.width, s.height, s.dpi, r,
                            s.trusted, s.imeHidden, s.helperUid, s.message));
                    for (FrameListener l : frameListeners) l.onFrame();
                }
            }
        };
        dm.registerDisplayListener(displayListener, new Handler(Looper.getMainLooper()));
    }

    private void unwatchDisplay() {
        if (displayListener != null) {
            try { app.getSystemService(DisplayManager.class).unregisterDisplayListener(displayListener); }
            catch (Throwable ignored) {}
            displayListener = null;
        }
    }

    private Surface openReader(int w, int h) {
        closeReader();
        frameThread = new HandlerThread("vscreen-frames");
        frameThread.start();
        ImageReader r;
        try {
            r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 4,
                    HardwareBuffer.USAGE_CPU_READ_OFTEN | HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE);
        } catch (Exception e) {
            Log.w(TAG, "ImageReader GPU usage fallback: " + e.getMessage());
            r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 4);
        }
        r.setOnImageAvailableListener(ir -> {
            Image img = null;
            try { img = ir.acquireLatestImage(); } catch (Throwable ignored) {}
            if (img == null) return;
            synchronized (frameLock) {
                if (previous != null) try { previous.close(); } catch (Throwable ignored) {}
                previous = latest;
                latest = img;
            }
            for (FrameListener l : frameListeners) {
                try { l.onFrame(); } catch (Throwable ignored) {}
            }
        }, new Handler(frameThread.getLooper()));
        reader = r;
        return r.getSurface();
    }

    private void closeReader() {
        synchronized (frameLock) {
            if (previous != null) try { previous.close(); } catch (Throwable ignored) {}
            if (latest != null) try { latest.close(); } catch (Throwable ignored) {}
            previous = null;
            latest = null;
        }
        if (reader != null) try { reader.close(); } catch (Throwable ignored) {}
        reader = null;
        if (frameThread != null) {
            frameThread.quitSafely();
            frameThread = null;
        }
    }

    Matrix bufferToLogical(int rotation, int w, int h) {
        Matrix m = new Matrix();
        m.postRotate(-90f * rotation);
        if (rotation == 1) m.postTranslate(0f, w);
        else if (rotation == 2) m.postTranslate(w, h);
        else if (rotation == 3) m.postTranslate(h, 0f);
        return m;
    }

    Bitmap hardwareFrame() {
        synchronized (frameLock) {
            if (latest == null) return null;
            try (HardwareBuffer hb = latest.getHardwareBuffer()) {
                if (hb == null) return null;
                return Bitmap.wrapHardwareBuffer(hb, ColorSpace.get(ColorSpace.Named.SRGB));
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    Bitmap screenshotBitmap(long waitMs) {
        long deadline = System.currentTimeMillis() + waitMs;
        while (System.currentTimeMillis() < deadline) {
            synchronized (frameLock) {
                if (latest != null) break;
            }
            try { Thread.sleep(50); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        Bitmap raw;
        synchronized (frameLock) {
            if (latest == null) return null;
            try {
                Image.Plane plane = latest.getPlanes()[0];
                int padded = plane.getRowStride() / plane.getPixelStride();
                Bitmap full = Bitmap.createBitmap(padded, latest.getHeight(), Bitmap.Config.ARGB_8888);
                ByteBuffer buf = plane.getBuffer();
                buf.rewind();
                full.copyPixelsFromBuffer(buf);
                if (padded == latest.getWidth()) {
                    raw = full;
                } else {
                    raw = Bitmap.createBitmap(full, 0, 0, latest.getWidth(), latest.getHeight());
                    full.recycle();
                }
            } catch (Throwable t) {
                try (HardwareBuffer hb = latest.getHardwareBuffer()) {
                    if (hb == null) return null;
                    Bitmap hw = Bitmap.createBitmap(Bitmap.wrapHardwareBuffer(hb, ColorSpace.get(ColorSpace.Named.SRGB)));
                    raw = hw.copy(Bitmap.Config.ARGB_8888, false);
                    hw.recycle();
                } catch (Throwable e2) {
                    return null;
                }
            }
        }
        int r = currentState.rotation;
        if (r == 0) return raw;
        Matrix m = new Matrix();
        m.postRotate(-90f * r);
        Bitmap rotated = Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), m, false);
        raw.recycle();
        return rotated;
    }

    byte[] screenshotJpeg(int maxWidth, int quality) {
        Bitmap bmp = screenshotBitmap(1500);
        if (bmp == null) return null;
        try {
            Bitmap scaled = bmp;
            if (maxWidth > 0 && bmp.getWidth() > maxWidth) {
                int newH = Math.max(1, Math.round(bmp.getHeight() * (maxWidth / (float) bmp.getWidth())));
                scaled = Bitmap.createScaledBitmap(bmp, maxWidth, newH, true);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, Math.max(10, Math.min(100, quality)), out);
            if (scaled != bmp) scaled.recycle();
            return out.toByteArray();
        } finally {
            bmp.recycle();
        }
    }

    private IBinder requireBinder() throws IOException {
        IBinder b = helper;
        if (!currentState.running() || b == null) throw new IOException("The virtual screen isn't running.");
        return b;
    }

    int launch(Intent intent) throws Exception {
        IBinder b = requireBinder();
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(VScreenService.DESCRIPTOR);
            data.writeInt(1);
            intent.writeToParcel(data, 0);
            b.transact(VScreenService.TRANSACTION_LAUNCH, data, reply, 0);
            reply.readException();
            return reply.readInt();
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    boolean swipe(float x1, float y1, float x2, float y2, long durationMs) throws Exception {
        IBinder b = requireBinder();
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(VScreenService.DESCRIPTOR);
            data.writeFloat(x1);
            data.writeFloat(y1);
            data.writeFloat(x2);
            data.writeFloat(y2);
            data.writeLong(durationMs);
            b.transact(VScreenService.TRANSACTION_SWIPE, data, reply, 0);
            reply.readException();
            return reply.readInt() != 0;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    boolean tap(float x, float y, boolean longPress) throws Exception {
        return swipe(x, y, x, y, longPress ? 700L : 50L);
    }

    void setOrientation(int mode) throws Exception {
        IBinder b = requireBinder();
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(VScreenService.DESCRIPTOR);
            data.writeInt(mode);
            if (!b.transact(VScreenService.TRANSACTION_ORIENTATION, data, reply, 0))
                throw new IOException("Restart virtual screen to use rotation");
            reply.readException();
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    boolean key(int keyCode, boolean longPress) throws Exception {
        IBinder b = requireBinder();
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(VScreenService.DESCRIPTOR);
            data.writeInt(keyCode);
            data.writeInt(longPress ? 1 : 0);
            b.transact(VScreenService.TRANSACTION_KEY, data, reply, 0);
            reply.readException();
            return reply.readInt() != 0;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    boolean typeText(String text) throws Exception {
        IBinder b = requireBinder();
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(VScreenService.DESCRIPTOR);
            data.writeString(text);
            b.transact(VScreenService.TRANSACTION_TEXT, data, reply, 0);
            reply.readException();
            return reply.readInt() != 0;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    void motionAsync(int action, float x, float y, long downTime) {
        inputExecutor.execute(() -> {
            try {
                IBinder b = requireBinder();
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(VScreenService.DESCRIPTOR);
                    data.writeInt(action);
                    data.writeFloat(x);
                    data.writeFloat(y);
                    data.writeLong(downTime);
                    b.transact(VScreenService.TRANSACTION_MOTION, data, reply, 0);
                    reply.readException();
                } finally {
                    data.recycle();
                    reply.recycle();
                }
            } catch (Throwable ignored) {}
        });
        markUsed(false);
    }

    List<Task> tasks() throws Exception {
        IBinder b = requireBinder();
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(VScreenService.DESCRIPTOR);
            b.transact(VScreenService.TRANSACTION_TASKS, data, reply, 0);
            reply.readException();
            int n = reply.readInt();
            List<Task> out = new ArrayList<>(Math.max(0, n));
            for (int i = 0; i < n; i++) {
                out.add(new Task(reply.readInt(), reply.readInt(), reply.readString(),
                        reply.readString(), reply.readInt() != 0));
            }
            return out;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    boolean moveTask(int taskId, int toDisplayId) throws Exception {
        IBinder b = requireBinder();
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(VScreenService.DESCRIPTOR);
            data.writeInt(taskId);
            data.writeInt(toDisplayId);
            b.transact(VScreenService.TRANSACTION_MOVE, data, reply, 0);
            reply.readException();
            return reply.readInt() != 0;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    boolean pullOver(String pkg) {
        int id = currentState.displayId;
        if (id < 0 || pkg == null) return false;
        try {
            for (Task t : tasks()) {
                if (pkg.equals(t.pkg) && t.displayId != id && t.displayId >= 0) {
                    return moveTask(t.taskId, id);
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    boolean keepOnVirtual(String pkg) {
        int id = currentState.displayId;
        if (id < 0 || pkg == null) return true;
        try {
            for (Task t : tasks()) {
                if (pkg.equals(t.pkg)) {
                    if (t.displayId == id || t.displayId < 0) return true;
                    return moveTask(t.taskId, id);
                }
            }
        } catch (Throwable ignored) {}
        return true;
    }

    boolean isOwnPackage(String pkg) {
        return pkg != null && pkg.startsWith(app.getPackageName());
    }

    private int[] transactInit(IBinder b) throws Exception {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(VScreenService.DESCRIPTOR);
            data.writeStrongBinder(appToken);
            b.transact(VScreenService.TRANSACTION_INIT, data, reply, 0);
            reply.readException();
            return new int[]{reply.readInt(), reply.readInt()};
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private int[] transactCreate(IBinder b, int w, int h, int dpi, Surface surface) throws Exception {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(VScreenService.DESCRIPTOR);
            data.writeInt(w);
            data.writeInt(h);
            data.writeInt(dpi);
            surface.writeToParcel(data, 0);
            b.transact(VScreenService.TRANSACTION_CREATE, data, reply, 0);
            reply.readException();
            return new int[]{reply.readInt(), reply.readInt(), reply.readInt(), reply.readInt()};
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private void transactSimple(IBinder b, int code) throws Exception {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(VScreenService.DESCRIPTOR);
            b.transact(code, data, reply, 0);
            reply.readException();
        } finally {
            data.recycle();
            reply.recycle();
        }
    }
}
