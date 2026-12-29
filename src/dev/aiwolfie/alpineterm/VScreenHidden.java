package dev.aiwolfie.alpineterm;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.Application;
import android.app.Instrumentation;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.hardware.input.InputManager;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IInterface;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Hidden Android APIs for the root/shell virtual screen helper process ({@link VScreenService}),
 * ported from AntiGem's VScreenHidden.
 */
@SuppressLint({"PrivateApi", "DiscouragedPrivateApi", "BlockedPrivateApi", "NewApi"})
final class VScreenHidden {
    private static final String TAG = "VScreenHelper";
    static final String SHELL_PACKAGE = "com.android.shell";

    static final int FLAG_PUBLIC = 1;
    static final int FLAG_PRESENTATION = 1 << 1;
    static final int FLAG_OWN_CONTENT_ONLY = 1 << 3;
    static final int FLAG_SUPPORTS_TOUCH = 1 << 6;
    static final int FLAG_ROTATES_WITH_CONTENT = 1 << 7;
    static final int FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 << 8;
    static final int FLAG_TRUSTED = 1 << 10;
    static final int FLAG_OWN_DISPLAY_GROUP = 1 << 11;
    static final int FLAG_ALWAYS_UNLOCKED = 1 << 12;
    static final int FLAG_TOUCH_FEEDBACK_DISABLED = 1 << 13;
    static final int FLAG_OWN_FOCUS = 1 << 14;
    static final int FLAG_DEVICE_DISPLAY_GROUP = 1 << 15;
    static final int FLAG_STEAL_TOP_FOCUS_DISABLED = 1 << 16;

    private static final int IME_POLICY_HIDE = 2;
    private static final int INJECT_ASYNC = 0;

    private static Object activityThread;
    private static boolean fakeThread;
    private static Context shellContext;
    private static IInterface activityManager;
    private static IInterface activityTaskManager;
    private static IInterface windowManager;
    private static InputManager inputManager;
    private static Method startActivityMethod;
    private static Method injectMethod;
    private static Method setDisplayIdMethod;

    static final class TaskInfoRow {
        final int taskId;
        final int displayId;
        final String pkg;
        final String activity;
        final boolean visible;

        TaskInfoRow(int taskId, int displayId, String pkg, String activity, boolean visible) {
            this.taskId = taskId;
            this.displayId = displayId;
            this.pkg = pkg;
            this.activity = activity;
            this.visible = visible;
        }
    }

    private VScreenHidden() {}

    private static synchronized Object getActivityThread() throws Exception {
        if (activityThread != null) return activityThread;
        Class<?> cls = Class.forName("android.app.ActivityThread");
        Object current = null;
        try {
            current = cls.getMethod("currentActivityThread").invoke(null);
        } catch (Throwable ignored) {}
        if (current == null) {
            Constructor<?> ctor = cls.getDeclaredConstructor();
            ctor.setAccessible(true);
            current = ctor.newInstance();
            Field sCurrent = cls.getDeclaredField("sCurrentActivityThread");
            sCurrent.setAccessible(true);
            sCurrent.set(null, current);
            Field mSystem = cls.getDeclaredField("mSystemThread");
            mSystem.setAccessible(true);
            mSystem.setBoolean(current, true);
            fillWorkarounds(cls, current);
            fakeThread = true;
        }
        activityThread = current;
        return current;
    }

    private static void fillWorkarounds(Class<?> cls, Object thread) {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                Class<?> internal = Class.forName("android.app.ActivityThreadInternal");
                Constructor<?> ctor = Class.forName("android.app.ConfigurationController")
                        .getDeclaredConstructor(internal);
                ctor.setAccessible(true);
                Field f = cls.getDeclaredField("mConfigurationController");
                f.setAccessible(true);
                f.set(thread, ctor.newInstance(thread));
            } catch (Throwable ignored) {}
        }
        try {
            Class<?> bindDataCls = Class.forName("android.app.ActivityThread$AppBindData");
            Constructor<?> ctor = bindDataCls.getDeclaredConstructor();
            ctor.setAccessible(true);
            Object data = ctor.newInstance();
            ApplicationInfo info = new ApplicationInfo();
            info.packageName = SHELL_PACKAGE;
            Field appInfo = bindDataCls.getDeclaredField("appInfo");
            appInfo.setAccessible(true);
            appInfo.set(data, info);
            Field bound = cls.getDeclaredField("mBoundApplication");
            bound.setAccessible(true);
            bound.set(thread, data);
        } catch (Throwable ignored) {}
    }

    static synchronized Context getContext() throws Exception {
        if (shellContext != null) return shellContext;
        Class<?> cls = Class.forName("android.app.ActivityThread");
        Object at = getActivityThread();
        Context sys = (Context) cls.getMethod("getSystemContext").invoke(at);
        Context wrapped = new ShellContext(sys);
        if (fakeThread) {
            try {
                Application app = Instrumentation.newApplication(Application.class, wrapped);
                Field f = cls.getDeclaredField("mInitialApplication");
                f.setAccessible(true);
                if (f.get(at) == null) f.set(at, app);
            } catch (Throwable ignored) {}
        }
        shellContext = wrapped;
        return wrapped;
    }

    private static final class ShellContext extends ContextWrapper {
        ShellContext(Context base) {
            super(base);
        }

        @Override public String getPackageName() { return SHELL_PACKAGE; }
        @Override public String getOpPackageName() { return SHELL_PACKAGE; }
        @Override public Context getApplicationContext() { return this; }

        @Override
        public AttributionSource getAttributionSource() {
            AttributionSource.Builder b = new AttributionSource.Builder(Process.myUid());
            if (Process.myUid() == 2000) b.setPackageName(SHELL_PACKAGE);
            return b.build();
        }

        @Override
        public Object getSystemService(String name) {
            Object service = super.getSystemService(name);
            if (service != null && Context.ACTIVITY_SERVICE.equals(name)) {
                try {
                    Field f = service.getClass().getDeclaredField("mContext");
                    f.setAccessible(true);
                    f.set(service, this);
                } catch (Throwable ignored) {}
            }
            return service;
        }
    }

    static void warmUp() throws Exception {
        getContext();
        try { getInputManager(); } catch (Throwable ignored) {}
    }

    private static IInterface getService(String name, String iface) throws Exception {
        IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class)
                .invoke(null, name);
        if (binder == null) throw new IllegalStateException("system service " + name + " not found");
        return (IInterface) Class.forName(iface + "$Stub")
                .getMethod("asInterface", IBinder.class)
                .invoke(null, binder);
    }

    private static synchronized IInterface getActivityManager() throws Exception {
        if (activityManager == null) {
            activityManager = getService(Context.ACTIVITY_SERVICE, "android.app.IActivityManager");
        }
        return activityManager;
    }

    private static synchronized IInterface getActivityTaskManager() throws Exception {
        if (activityTaskManager == null) {
            activityTaskManager = getService("activity_task", "android.app.IActivityTaskManager");
        }
        return activityTaskManager;
    }

    private static synchronized IInterface getWindowManager() throws Exception {
        if (windowManager == null) {
            windowManager = getService(Context.WINDOW_SERVICE, "android.view.IWindowManager");
        }
        return windowManager;
    }

    private static synchronized InputManager getInputManager() throws Exception {
        if (inputManager == null) {
            inputManager = (InputManager) getContext().getSystemService(Context.INPUT_SERVICE);
        }
        return inputManager;
    }

    static int displayFlags(boolean trusted, int sdkInt) {
        int f = FLAG_PUBLIC | FLAG_PRESENTATION | FLAG_OWN_CONTENT_ONLY | FLAG_SUPPORTS_TOUCH
                | FLAG_ROTATES_WITH_CONTENT | FLAG_DESTROY_CONTENT_ON_REMOVAL;
        if (sdkInt >= 33) f |= FLAG_TOUCH_FEEDBACK_DISABLED;
        if (!trusted) return f;
        f |= FLAG_TRUSTED;
        if (sdkInt >= 31) f |= FLAG_OWN_DISPLAY_GROUP;
        if (sdkInt >= 33) f |= FLAG_ALWAYS_UNLOCKED;
        if (sdkInt >= 34) f |= FLAG_OWN_FOCUS | FLAG_DEVICE_DISPLAY_GROUP;
        if (sdkInt >= 35) f |= FLAG_STEAL_TOP_FOCUS_DISABLED;
        return f;
    }

    static VirtualDisplay createDisplay(String name, int width, int height, int dpi, Surface surface, int flags) throws Exception {
        Constructor<DisplayManager> ctor = DisplayManager.class.getDeclaredConstructor(Context.class);
        ctor.setAccessible(true);
        DisplayManager dm = ctor.newInstance(getContext());
        VirtualDisplay vd = dm.createVirtualDisplay(name, width, height, dpi, surface, flags);
        if (vd == null) throw new IllegalStateException("Android returned no virtual display");
        return vd;
    }

    // Only the helper's own secondary display may be changed. Never use global rotation APIs.
    static void setOrientation(int id, int mode) throws Exception {
        if (id <= 0 || mode < 0 || mode > 2) throw new IllegalArgumentException("Invalid display or orientation");
        IInterface wm = getWindowManager();
        Class<?> api = wm.getClass();
        boolean auto = mode == 0;
        // IWindowManager FIXED_TO_USER_ROTATION_DISABLED / ENABLED
        api.getMethod("setFixedToUserRotation", int.class, int.class).invoke(wm, id, auto ? 1 : 2);
        try {
            if (auto) {
                try {
                    api.getMethod("setIgnoreOrientationRequest", int.class, boolean.class).invoke(wm, id, false);
                } catch (ReflectiveOperationException optional) {
                    Log.d(TAG, "Orientation request policy unavailable", optional);
                }
                try {
                    api.getMethod("thawDisplayRotation", int.class, String.class).invoke(wm, id, "AlpineTerm");
                } catch (NoSuchMethodException older) {
                    api.getMethod("thawDisplayRotation", int.class).invoke(wm, id);
                }
            } else {
                int rotation = mode == 1 ? 1 : 0;
                try {
                    api.getMethod("freezeDisplayRotation", int.class, int.class, String.class)
                            .invoke(wm, id, rotation, "AlpineTerm");
                } catch (NoSuchMethodException older) {
                    api.getMethod("freezeDisplayRotation", int.class, int.class).invoke(wm, id, rotation);
                }
            }
        } catch (Exception failure) {
            if (!auto) api.getMethod("setFixedToUserRotation", int.class, int.class).invoke(wm, id, 1);
            throw failure;
        }
    }

    static boolean hideIme(int displayId) {
        if (Build.VERSION.SDK_INT < 31) return false;
        try {
            IInterface wm = getWindowManager();
            wm.getClass().getMethod("setDisplayImePolicy", int.class, int.class)
                    .invoke(wm, displayId, IME_POLICY_HIDE);
            return true;
        } catch (Throwable e) {
            Log.w(TAG, "setDisplayImePolicy: " + (e.getCause() != null ? e.getCause() : e));
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    static PowerManager.WakeLock displayWakeLock(int displayId) {
        if (Build.VERSION.SDK_INT < 31) return null;
        try {
            PowerManager pm = (PowerManager) getContext().getSystemService(Context.POWER_SERVICE);
            Method m = PowerManager.class.getMethod("newWakeLock", int.class, String.class, int.class);
            int flags = PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP;
            PowerManager.WakeLock wl = (PowerManager.WakeLock) m.invoke(pm, flags, "AlpineTerm:vscreen", displayId);
            if (wl != null) {
                wl.setReferenceCounted(false);
                wl.acquire();
            }
            return wl;
        } catch (Throwable e) {
            Log.w(TAG, "display wake lock: " + (e.getCause() != null ? e.getCause() : e));
            return null;
        }
    }

    static int startActivity(Intent intent, int displayId) throws Exception {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Bundle options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle();
        if (startActivityMethod == null) {
            Class<?> appThread = Class.forName("android.app.IApplicationThread");
            Class<?> profiler = Class.forName("android.app.ProfilerInfo");
            startActivityMethod = getActivityManager().getClass().getMethod(
                    "startActivityAsUser",
                    appThread, String.class, Intent.class, String.class,
                    IBinder.class, String.class, int.class, int.class,
                    profiler, Bundle.class, int.class);
        }
        try {
            return (Integer) startActivityMethod.invoke(
                    getActivityManager(), null, SHELL_PACKAGE, intent, null,
                    null, null, 0, 0, null, options, -2 /* USER_CURRENT */);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            throw new IllegalStateException(cause != null && cause.getMessage() != null ? cause.getMessage() : "startActivity failed");
        }
    }

    @SuppressWarnings("deprecation")
    static List<TaskInfoRow> tasks() throws Exception {
        ActivityManager am = (ActivityManager) getContext().getSystemService(Context.ACTIVITY_SERVICE);
        Field displayField = null;
        Field visibleField = null;
        try { displayField = Class.forName("android.app.TaskInfo").getField("displayId"); } catch (Throwable ignored) {}
        try {
            visibleField = Class.forName("android.app.TaskInfo").getDeclaredField("isVisible");
            visibleField.setAccessible(true);
        } catch (Throwable ignored) {}

        List<ActivityManager.RunningTaskInfo> running = am.getRunningTasks(100);
        List<TaskInfoRow> result = new ArrayList<>(running.size());
        for (ActivityManager.RunningTaskInfo t : running) {
            android.content.ComponentName top = t.topActivity != null ? t.topActivity : t.baseActivity;
            int disp = displayField != null ? displayField.getInt(t) : -1;
            boolean vis = visibleField == null || visibleField.getBoolean(t);
            String pkg = top != null ? top.getPackageName() : "";
            String act = top != null ? top.getClassName() : "";
            result.add(new TaskInfoRow(t.taskId, disp, pkg, act, vis));
        }
        return result;
    }

    static boolean moveTask(int taskId, int displayId) {
        try {
            IInterface atm = getActivityTaskManager();
            String name = Build.VERSION.SDK_INT >= 31 ? "moveRootTaskToDisplay" : "moveStackToDisplay";
            atm.getClass().getMethod(name, int.class, int.class).invoke(atm, taskId, displayId);
            return true;
        } catch (Throwable e) {
            Log.w(TAG, "moveRootTaskToDisplay: " + (e.getCause() != null ? e.getCause() : e));
        }
        try {
            java.lang.Process p = Runtime.getRuntime().exec(new String[]{
                    "/system/bin/am", "display", "move-stack",
                    String.valueOf(taskId), String.valueOf(displayId)
            });
            return p.waitFor() == 0;
        } catch (Throwable e) {
            return false;
        }
    }

    private static boolean inject(InputEvent event, int displayId) throws Exception {
        if (injectMethod == null) {
            injectMethod = InputManager.class.getMethod("injectInputEvent", InputEvent.class, int.class);
        }
        if (setDisplayIdMethod == null) {
            setDisplayIdMethod = InputEvent.class.getMethod("setDisplayId", int.class);
        }
        setDisplayIdMethod.invoke(event, displayId);
        try {
            return (Boolean) injectMethod.invoke(getInputManager(), event, INJECT_ASYNC);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            throw new IllegalStateException(cause != null && cause.getMessage() != null ? cause.getMessage() : "injectInputEvent failed");
        }
    }

    static boolean motion(int displayId, int action, float x, float y, long downTime, long eventTime) throws Exception {
        MotionEvent.PointerProperties[] props = {new MotionEvent.PointerProperties()};
        props[0].id = 0;
        props[0].toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords()};
        coords[0].x = x;
        coords[0].y = y;
        coords[0].pressure = action == MotionEvent.ACTION_UP ? 0f : 1f;
        coords[0].size = 1f;
        MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, 1, props, coords,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        try {
            return inject(event, displayId);
        } finally {
            event.recycle();
        }
    }

    static boolean key(int displayId, int keyCode, boolean longPress) throws Exception {
        long now = SystemClock.uptimeMillis();
        KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD);
        boolean ok = inject(down, displayId);
        if (longPress) {
            Thread.sleep(500);
            KeyEvent lp = new KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, keyCode, 1, 0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM | KeyEvent.FLAG_LONG_PRESS, InputDevice.SOURCE_KEYBOARD);
            ok = inject(lp, displayId) && ok;
        }
        KeyEvent up = new KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, keyCode, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD);
        return inject(up, displayId) && ok;
    }

    static boolean typeText(int displayId, String text) throws Exception {
        if (text == null || text.isEmpty()) return true;
        KeyCharacterMap kcm = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD);
        KeyEvent[] events = kcm.getEvents(text.toCharArray());
        if (events != null) {
            boolean ok = true;
            for (KeyEvent ev : events) {
                ok = inject(ev, displayId) && ok;
            }
            return ok;
        }
        java.lang.Process p = new ProcessBuilder("/system/bin/input", "-d", String.valueOf(displayId), "text", text).start();
        return p.waitFor() == 0;
    }

    static Bundle callProvider(String authority, int userId, String method, String arg, Bundle extras) throws Exception {
        Binder token = new Binder();
        IInterface am = getActivityManager();
        Object holder;
        try {
            holder = am.getClass().getMethod("getContentProviderExternal",
                    String.class, int.class, IBinder.class, String.class)
                    .invoke(am, authority, userId, token, authority);
        } catch (NoSuchMethodException ignored) {
            holder = am.getClass().getMethod("getContentProviderExternal",
                    String.class, int.class, IBinder.class)
                    .invoke(am, authority, userId, token);
        }
        if (holder == null) throw new IllegalStateException("provider " + authority + " not found");
        Field pf = holder.getClass().getDeclaredField("provider");
        pf.setAccessible(true);
        Object provider = pf.get(holder);
        if (provider == null) throw new IllegalStateException("provider " + authority + " has no binder");
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                AttributionSource.Builder b = new AttributionSource.Builder(Process.myUid());
                if (Process.myUid() == 2000) b.setPackageName(SHELL_PACKAGE);
                AttributionSource src = b.build();
                return (Bundle) provider.getClass().getMethod("call",
                        AttributionSource.class, String.class, String.class, String.class, Bundle.class)
                        .invoke(provider, src, authority, method, arg, extras);
            } else {
                return (Bundle) provider.getClass().getMethod("call",
                        String.class, String.class, String.class, String.class, String.class, Bundle.class)
                        .invoke(provider, SHELL_PACKAGE, null, authority, method, arg, extras);
            }
        } finally {
            try {
                am.getClass().getMethod("removeContentProviderExternal", String.class, IBinder.class)
                        .invoke(am, authority, token);
            } catch (Throwable ignored) {}
        }
    }
}
