package dev.aiwolfie.alpineterm;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/** Entry point of the virtual screen helper started via {@code app_process} as root/shell. */
public final class VScreenMain {
    private static final String TAG = "VScreenHelper";

    public static void main(String[] args) {
        if (args.length < 4) {
            System.err.println("usage: VScreenMain <authority> <token> <userId> <appUid>");
            System.exit(2);
            return;
        }
        String authority = args[0];
        String token = args[1];
        int userId = 0;
        int appUid = -1;
        try { userId = Integer.parseInt(args[2]); } catch (NumberFormatException ignored) {}
        try { appUid = Integer.parseInt(args[3]); } catch (NumberFormatException ignored) {}

        if (Looper.getMainLooper() == null) Looper.prepareMainLooper();
        try { VScreenHidden.warmUp(); } catch (Throwable e) { Log.w(TAG, "warm-up failed", e); }

        VScreenService service = new VScreenService();
        if (appUid > 0) service.expectOwner(appUid);
        try {
            Bundle extras = new Bundle();
            extras.putBinder(VScreenBinderProvider.EXTRA_BINDER, service);
            Bundle reply = VScreenHidden.callProvider(authority, userId, VScreenBinderProvider.METHOD_BINDER, token, extras);
            if (reply == null || !reply.getBoolean(VScreenBinderProvider.EXTRA_OK, false)) {
                Log.e(TAG, "AlpineTerm rejected helper binder");
                System.exit(1);
                return;
            }
        } catch (Throwable e) {
            Log.e(TAG, "Can't reach provider " + authority, e);
            System.exit(1);
            return;
        }

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (!service.initialized) System.exit(0);
        }, 30_000L);
        Looper.loop();
    }
}
