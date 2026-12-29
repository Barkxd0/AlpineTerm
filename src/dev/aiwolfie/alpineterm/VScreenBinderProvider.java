package dev.aiwolfie.alpineterm;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;

/**
 * Receives the virtual screen helper's binder from {@link VScreenMain} (shell/root only).
 */
public final class VScreenBinderProvider extends ContentProvider {
    static final String METHOD_BINDER = "binder";
    static final String EXTRA_BINDER = "binder";
    static final String EXTRA_OK = "ok";

    static String authority(String packageName) {
        return packageName + ".vscreen";
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!METHOD_BINDER.equals(method)) return null;
        int uid = Binder.getCallingUid();
        if (uid != 0 && uid != 2000) return null;
        if (extras == null) return null;
        IBinder binder = extras.getBinder(EXTRA_BINDER);
        if (binder == null) return null;
        boolean ok = VScreenManager.get(getContext()).onHelperBinder(arg == null ? "" : arg, binder);
        Bundle out = new Bundle();
        out.putBoolean(EXTRA_OK, ok);
        return out;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
