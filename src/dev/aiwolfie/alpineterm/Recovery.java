package dev.aiwolfie.alpineterm;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;

public final class Recovery extends Application {
    private static final String PREFS = "interface_recovery";

    @Override public void onCreate() {
        super.onCreate();
        final String version = installedVersion(this);
        new Thread(()->ProjectStorage.output(this),"output-folder").start();
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        if (previous == null) return;
        Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> {
            try {
                // Store exception types and frame locations only. Never store terminal output.
                StringBuilder report = new StringBuilder("Alpine Terminal " + version + " / Android API ")
                        .append(android.os.Build.VERSION.SDK_INT);
                Throwable current = failure;
                for (int i = 0; current != null && i < 4; i++, current = current.getCause()) {
                    report.append("\n").append(current.getClass().getName());
                    StackTraceElement[] frames = current.getStackTrace();
                    for (int n = 0; n < Math.min(frames.length, 12); n++)
                        report.append("\n").append(frames[n]);
                }
                prefs.edit().putBoolean("modern",false).putString("report", report.toString()).commit();
            } finally {
                previous.uncaughtException(thread, failure);
            }
        });
    }

    static String installedVersion(android.content.Context context) {
        if (context == null) return "unknown";
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException missing) {
            return "unknown";
        }
    }

    static SharedPreferences prefs(Activity activity) {
        return activity.getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    static void open(Activity activity, boolean modern) {
        prefs(activity).edit().putBoolean("modern", modern).commit();
        activity.startActivity(new Intent(activity, modern ? MainActivity.class : ClassicActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        activity.finish();
    }
}
