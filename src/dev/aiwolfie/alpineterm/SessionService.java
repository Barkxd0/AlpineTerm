package dev.aiwolfie.alpineterm;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;

public final class SessionService extends Service {
    private static final String CHANNEL = "alpine_sessions";
    private static final String TOGGLE = "alpine.wake";
    private static final String EXIT = "alpine.exit";
    private static final int ID = 184;
    // All activity, session lifecycle and service callbacks here run on the main looper.
    private static final LinkedHashMap<AlpineSession, Activity> live = new LinkedHashMap<>();
    static ChatTurn turn;
    static volatile boolean chatVisible;
    private static SessionService active;
    private static volatile boolean openCodeUiActive;
    private static volatile String openCodeUiDetail = "OpenCode silent service";

    private static final android.os.Handler idleHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private static volatile java.util.concurrent.CountDownLatch idleStop;
    static boolean idleStopped, webVisible;
    private static final Runnable idleTimer=SessionService::stopIdle;
    static void scheduleIdle(Context context) {
        idleHandler.removeCallbacks(idleTimer);
        if(chatVisible || webVisible || turn!=null || !openCodeUiActive) return;
        int minutes=context.getSharedPreferences("chat",MODE_PRIVATE).getInt("idleMinutes",0);
        if(minutes==15 || minutes==30 || minutes==60) idleHandler.postDelayed(idleTimer,minutes*60000L);
    }
    private static void stopIdle() {
        if(active==null || chatVisible || webVisible || turn!=null || !openCodeUiActive || idleStop!=null) return;
        if(AgentQueue.busy || OpenCodeBridge.isInstalling()) { scheduleIdle(active); return; }
        for(AlpineSession shell:live.keySet()) {
            if(shell.openCodeId!=null || shell.chatKey!=null) { scheduleIdle(active); return; }
        }
        idleStopped=true;
        java.util.concurrent.CountDownLatch pending=new java.util.concurrent.CountDownLatch(1);
        idleStop=pending;
        OpenCodeBridge.stopServiceAsync(active,()->{ pending.countDown(); idleStop=null; });
    }
    static boolean stoppingIdle() { return idleStop!=null; }
    static void waitForIdleStop() throws InterruptedException {
        java.util.concurrent.CountDownLatch pending=idleStop;
        if(pending!=null) pending.await();
    }

    private PowerManager.WakeLock lock;
    private boolean exiting;

    static void register(AlpineSession shell, Activity owner) {
        live.put(shell, owner);
        ensureStarted(owner);
    }

    /** Keeps OpenCode running silently in a low-priority notification when UI mode is used without Terminal. */
    static void setOpenCodeUi(Context context, boolean running, String detail) {
        if (context == null) return;
        openCodeUiActive = running;
        if (detail != null && !detail.trim().isEmpty()) {
            openCodeUiDetail = detail.trim();
        }
        Context app = context.getApplicationContext();
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            scheduleIdle(app);
            if (running) {
                ensureStarted(app);
            } else if (active != null && !active.exiting) {
                if (live.isEmpty()) active.shutdown();
                else active.publish();
            }
        });
    }

    private static void ensureStarted(Context ctx) {
        if (active != null && !active.exiting) {
            active.publish();
            return;
        }
        try {
            ctx.startForegroundService(new Intent(ctx, SessionService.class));
        } catch (IllegalStateException | SecurityException e) {
            Log.w("AlpineTerm", "Unable to start session notification", e);
        }
    }

    // The initial foreground post may precede the Android permission dialog.
    static void restoreNotification() {
        SessionService service = active;
        if (service == null || service.exiting || (live.isEmpty() && !openCodeUiActive)) return;
        NotificationManager manager = service.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) return;
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        if (channel == null || channel.getImportance() == NotificationManager.IMPORTANCE_NONE) return;
        for (android.service.notification.StatusBarNotification posted : manager.getActiveNotifications()) {
            if (posted.getId() == ID) return;
        }
        service.publish();
    }

    static void unregister(AlpineSession shell) {
        if (live.remove(shell) == null || active == null || active.exiting) return;
        if (live.isEmpty() && !openCodeUiActive) active.shutdown();
        else active.publish();
    }

    @Override public void onCreate() {
        super.onCreate();
        active = this;
        NotificationChannel channel = new NotificationChannel(CHANNEL,
                "Background workspace", NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        channel.setSound(null, null);
        channel.enableVibration(false);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        lock = getSystemService(PowerManager.class).newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "AlpineTerminal:Sessions");
        lock.setReferenceCounted(false);
    }

    private PendingIntent control(String action) {
        return PendingIntent.getService(this, 0, new Intent(this, SessionService.class).setAction(action),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void publish() {
        int count = live.size();
        Activity owner = count == 0 ? null : live.values().iterator().next();
        boolean chat = turn!=null || (openCodeUiActive && getSharedPreferences("chat",MODE_PRIVATE)
                .getBoolean("resumeChat",false));
        Class<?> target = chat ? ChatActivity.class : owner != null ? owner.getClass() : MainActivity.class;
        Intent show = new Intent(this, target)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | (chat ? Intent.FLAG_ACTIVITY_REORDER_TO_FRONT : Intent.FLAG_ACTIVITY_CLEAR_TOP));
        PendingIntent open = PendingIntent.getActivity(this, 1, show,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        boolean awake = lock.isHeld();
        String text;
        if (count > 0 && openCodeUiActive) {
            text = count + (count == 1 ? " shell" : " shells") + " · " + openCodeUiDetail;
        } else if (count > 0) {
            text = count + (count == 1 ? " session" : " sessions");
        } else {
            text = openCodeUiDetail;
        }
        if (awake) text += " · CPU awake";

        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.terminal_status).setColor(0xff208fcd)
                .setCategory(Notification.CATEGORY_SERVICE).setOngoing(true)
                .setShowWhen(false).setOnlyAlertOnce(true).setContentIntent(open)
                .setContentTitle("Alpine Terminal").setContentText(text)
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,
                        "Exit", control(EXIT)).build())
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_lock_idle_charging,
                        awake ? "Release wake lock" : "Stay awake", control(TOGGLE)).build());
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        startForeground(ID, builder.build());
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        String action = intent == null ? null : intent.getAction();
        if (EXIT.equals(action)) {
            exiting = true;
            openCodeUiActive = false;
            getSharedPreferences("chat",MODE_PRIVATE).edit().putBoolean("resumeChat",false).apply();
            if (turn != null) { turn.checkpoint(); turn.stop(); turn=null; }
            LinkedHashSet<Activity> owners = new LinkedHashSet<>(live.values());
            for (AlpineSession shell : new ArrayList<>(live.keySet())) shell.close();
            OpenCodeBridge.shutdown();
            for (Activity owner : owners) if (!owner.isDestroyed()) owner.finishAndRemoveTask();
            shutdown();
        } else if (live.isEmpty() && !openCodeUiActive) {
            shutdown();
        } else {
            if (TOGGLE.equals(action)) {
                if (lock.isHeld()) lock.release();
                else lock.acquire();
            }
            publish();
        }
        return START_NOT_STICKY;
    }

    private void shutdown() {
        if (active == this) active = null;
        if (lock != null && lock.isHeld()) lock.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onDestroy() {
        if (active == this) active = null;
        if (lock != null && lock.isHeld()) lock.release();
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
