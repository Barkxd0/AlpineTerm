package dev.aiwolfie.alpineterm;

import android.content.Intent;
import android.hardware.display.VirtualDisplay;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.Surface;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Virtual screen Binder service running inside the root/shell {@code app_process} helper
 * ({@link VScreenMain}). Ported from AntiGem's VScreenService.
 */
final class VScreenService extends Binder {
    private static final String TAG = "VScreenHelper";
    static final String NAME = "AlpineTerm virtual screen";
    static final String DESCRIPTOR = "dev.aiwolfie.alpineterm.VScreenService";
    private static final int FLAG_DISPLAY_TRUSTED = 1 << 7;

    static final int TRANSACTION_INIT = FIRST_CALL_TRANSACTION;
    static final int TRANSACTION_CREATE = FIRST_CALL_TRANSACTION + 1;
    static final int TRANSACTION_SET_SURFACE = FIRST_CALL_TRANSACTION + 2;
    static final int TRANSACTION_RELEASE = FIRST_CALL_TRANSACTION + 3;
    static final int TRANSACTION_LAUNCH = FIRST_CALL_TRANSACTION + 4;
    static final int TRANSACTION_MOTION = FIRST_CALL_TRANSACTION + 5;
    static final int TRANSACTION_SWIPE = FIRST_CALL_TRANSACTION + 6;
    static final int TRANSACTION_KEY = FIRST_CALL_TRANSACTION + 7;
    static final int TRANSACTION_TASKS = FIRST_CALL_TRANSACTION + 8;
    static final int TRANSACTION_MOVE = FIRST_CALL_TRANSACTION + 9;
    static final int TRANSACTION_TEXT = FIRST_CALL_TRANSACTION + 10;
    static final int TRANSACTION_EXIT = FIRST_CALL_TRANSACTION + 11;

    private volatile int ownerUid = -1;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();
    private VirtualDisplay display;
    private int[] createdDisplay;
    private Surface surface;
    static final int TRANSACTION_ORIENTATION = FIRST_CALL_TRANSACTION + 12;
    private int displayId = -1;
    private PowerManager.WakeLock wakeLock;
    volatile boolean initialized;

    VScreenService() {
        attachInterface(null, DESCRIPTOR);
    }

    void expectOwner(int uid) {
        ownerUid = uid;
    }

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
        if (code < FIRST_CALL_TRANSACTION || code > TRANSACTION_ORIENTATION) {
            try { return super.onTransact(code, data, reply, flags); } catch (Exception e) { return false; }
        }
        data.enforceInterface(DESCRIPTOR);
        int caller = getCallingUid();
        if (code == TRANSACTION_INIT) {
            synchronized (lock) {
                if (ownerUid == -1) ownerUid = caller;
            }
        }
        if (caller != ownerUid) {
            if (reply != null) reply.writeException(new SecurityException("not AlpineTerm's caller"));
            return true;
        }
        try {
            switch (code) {
                case TRANSACTION_INIT: {
                    IBinder token = data.readStrongBinder();
                    if (token != null) {
                        try {
                            token.linkToDeath(() -> {
                                Log.i(TAG, "AlpineTerm died: closing");
                                try { onMain(this::release); } catch (Throwable ignored) {}
                                System.exit(0);
                            }, 0);
                        } catch (Throwable ignored) {}
                    }
                    initialized = true;
                    if (reply != null) {
                        reply.writeNoException();
                        reply.writeInt(Process.myUid());
                        reply.writeInt(Build.VERSION.SDK_INT);
                    }
                    break;
                }
                case TRANSACTION_CREATE: {
                    int w = data.readInt();
                    int h = data.readInt();
                    int dpi = data.readInt();
                    Surface s = Surface.CREATOR.createFromParcel(data);
                    int[] created = onMain(() -> create(w, h, dpi, s));
                    if (reply != null) {
                        reply.writeNoException();
                        reply.writeInt(created[0]);
                        reply.writeInt(created[1]);
                        reply.writeInt((created[1] & VScreenHidden.FLAG_TRUSTED) != 0 ? 1 : 0);
                        reply.writeInt(created[2]);
                    }
                    break;
                }
                case TRANSACTION_SET_SURFACE: {
                    int w = data.readInt();
                    int h = data.readInt();
                    int dpi = data.readInt();
                    Surface s = Surface.CREATOR.createFromParcel(data);
                    onMain(() -> {
                        synchronized (lock) {
                            if (display == null) throw new IllegalStateException("no virtual screen");
                            display.setSurface(s);
                            display.resize(w, h, dpi);
                            if (surface != null) surface.release();
                            surface = s;
                        }
                        return null;
                    });
                    if (reply != null) reply.writeNoException();
                    break;
                }
                case TRANSACTION_ORIENTATION: {
                    int mode = data.readInt();
                    onMain(() -> {
                        VScreenHidden.setOrientation(currentDisplay(), mode);
                        return null;
                    });
                    if (reply != null) reply.writeNoException();
                    break;
                }
                case TRANSACTION_RELEASE: {
                    onMain(this::release);
                    if (reply != null) reply.writeNoException();
                    break;
                }
                case TRANSACTION_LAUNCH: {
                    if (data.readInt() == 0) throw new IllegalArgumentException("no intent");
                    Intent intent = Intent.CREATOR.createFromParcel(data);
                    int result = VScreenHidden.startActivity(intent, currentDisplay());
                    if (reply != null) {
                        reply.writeNoException();
                        reply.writeInt(result);
                    }
                    break;
                }
                case TRANSACTION_MOTION: {
                    int action = data.readInt();
                    float x = data.readFloat();
                    float y = data.readFloat();
                    long downTime = data.readLong();
                    boolean ok = VScreenHidden.motion(currentDisplay(), action, x, y, downTime, SystemClock.uptimeMillis());
                    if (reply != null) {
                        reply.writeNoException();
                        reply.writeInt(ok ? 1 : 0);
                    }
                    break;
                }
                case TRANSACTION_SWIPE: {
                    float x1 = data.readFloat();
                    float y1 = data.readFloat();
                    float x2 = data.readFloat();
                    float y2 = data.readFloat();
                    long ms = data.readLong();
                    boolean ok = swipe(currentDisplay(), x1, y1, x2, y2, ms);
                    if (reply != null) {
                        reply.writeNoException();
                        reply.writeInt(ok ? 1 : 0);
                    }
                    break;
                }
                case TRANSACTION_KEY: {
                    int keyCode = data.readInt();
                    boolean lp = data.readInt() != 0;
                    boolean ok = VScreenHidden.key(currentDisplay(), keyCode, lp);
                    if (reply != null) {
                        reply.writeNoException();
                        reply.writeInt(ok ? 1 : 0);
                    }
                    break;
                }
                case TRANSACTION_TASKS: {
                    List<VScreenHidden.TaskInfoRow> tasks = VScreenHidden.tasks();
                    if (reply != null) {
                        reply.writeNoException();
                        reply.writeInt(tasks.size());
                        for (VScreenHidden.TaskInfoRow t : tasks) {
                            reply.writeInt(t.taskId);
                            reply.writeInt(t.displayId);
                            reply.writeString(t.pkg);
                            reply.writeString(t.activity);
                            reply.writeInt(t.visible ? 1 : 0);
                        }
                    }
                    break;
                }
                case TRANSACTION_MOVE: {
                    int taskId = data.readInt();
                    int target = data.readInt();
                    boolean ok = VScreenHidden.moveTask(taskId, target);
                    if (reply != null) {
                        reply.writeNoException();
                        reply.writeInt(ok ? 1 : 0);
                    }
                    break;
                }
                case TRANSACTION_TEXT: {
                    String text = data.readString();
                    boolean ok = VScreenHidden.typeText(currentDisplay(), text);
                    if (reply != null) {
                        reply.writeNoException();
                        reply.writeInt(ok ? 1 : 0);
                    }
                    break;
                }
                case TRANSACTION_EXIT: {
                    try { onMain(this::release); } catch (Throwable ignored) {}
                    if (reply != null) reply.writeNoException();
                    new Thread(() -> {
                        try { Thread.sleep(200); } catch (InterruptedException ignored) {}
                        System.exit(0);
                    }).start();
                    break;
                }
            }
        } catch (Throwable e) {
            Log.w(TAG, "transaction " + code + " failed", e);
            if (reply != null) {
                reply.writeException(new IllegalStateException(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
            }
        }
        return true;
    }

    private interface Block<T> { T run() throws Exception; }

    private <T> T onMain(Block<T> block) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper()) return block.run();
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        main.post(() -> {
            try { result.set(block.run()); }
            catch (Throwable t) { error.set(t); }
            finally { latch.countDown(); }
        });
        if (!latch.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("the helper's main thread didn't answer");
        if (error.get() != null) {
            Throwable t = error.get();
            if (t instanceof Exception) throw (Exception) t;
            throw new RuntimeException(t);
        }
        return result.get();
    }

    private int currentDisplay() {
        synchronized (lock) {
            if (display == null) throw new IllegalStateException("no virtual screen");
            return displayId;
        }
    }

    private int[] create(int w, int h, int dpi, Surface s) throws Exception {
        synchronized (lock) {
            if (createdDisplay != null) {
                s.release();
                return createdDisplay;
            }
            int flags = VScreenHidden.displayFlags(true, Build.VERSION.SDK_INT);
            VirtualDisplay d;
            try {
                VScreenHidden.warmUp();
                try {
                    d = VScreenHidden.createDisplay(NAME, w, h, dpi, s, flags);
                } catch (SecurityException e) {
                    Log.w(TAG, "trusted display refused, retrying without privileged flags: " + e.getMessage());
                    flags = VScreenHidden.displayFlags(false, Build.VERSION.SDK_INT);
                    d = VScreenHidden.createDisplay(NAME, w, h, dpi, s, flags);
                }
            } catch (Throwable t) {
                s.release();
                throw t;
            }
            display = d;
            surface = s;
            displayId = d.getDisplay().getDisplayId();
            boolean trusted;
            try {
                trusted = (Boolean) d.getDisplay().getClass().getMethod("isTrusted").invoke(d.getDisplay());
            } catch (Throwable ignored) {
                trusted = (d.getDisplay().getFlags() & FLAG_DISPLAY_TRUSTED) != 0;
            }
            try { VScreenHidden.setOrientation(displayId, 0); }
            catch (Exception e) { Log.w(TAG, "Using system rotation policy", e); }
            boolean imeHidden = VScreenHidden.hideIme(displayId);
            boolean ownGroup = trusted && (flags & VScreenHidden.FLAG_OWN_DISPLAY_GROUP) != 0;
            wakeLock = ownGroup ? VScreenHidden.displayWakeLock(displayId) : null;
            createdDisplay = new int[]{displayId, trusted ? VScreenHidden.FLAG_TRUSTED : 0, imeHidden ? 1 : 0};
            Log.i(TAG, "display " + displayId + " " + w + "x" + h + "/" + dpi + " trusted=" + trusted);
            return createdDisplay;
        }
    }

    private Object release() {
        synchronized (lock) {
            try { if (wakeLock != null) wakeLock.release(); } catch (Throwable ignored) {}
            wakeLock = null;
            try { if (display != null) display.release(); } catch (Throwable ignored) {}
            try { if (surface != null) surface.release(); } catch (Throwable ignored) {}
            display = null;
            createdDisplay = null;
            surface = null;
            displayId = -1;
            return null;
        }
    }

    private boolean swipe(int dispId, float x1, float y1, float x2, float y2, long durationMs) throws Exception {
        long down = SystemClock.uptimeMillis();
        boolean ok = VScreenHidden.motion(dispId, MotionEvent.ACTION_DOWN, x1, y1, down, down);
        long duration = Math.max(1L, Math.min(60_000L, durationMs));
        if (x1 == x2 && y1 == y2) {
            Thread.sleep(duration);
        } else {
            int steps = (int) Math.max(2L, Math.min(600L, duration / 10L));
            for (int i = 1; i <= steps; i++) {
                Thread.sleep(duration / steps);
                float f = i / (float) steps;
                ok = VScreenHidden.motion(dispId, MotionEvent.ACTION_MOVE,
                        x1 + (x2 - x1) * f, y1 + (y2 - y1) * f, down, SystemClock.uptimeMillis()) && ok;
            }
        }
        return VScreenHidden.motion(dispId, MotionEvent.ACTION_UP, x2, y2, down, SystemClock.uptimeMillis()) && ok;
    }
}
