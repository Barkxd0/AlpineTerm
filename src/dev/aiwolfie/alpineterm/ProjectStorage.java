package dev.aiwolfie.alpineterm;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Environment;
import android.provider.Settings;
import android.widget.Toast;

import java.io.File;
import java.util.List;

final class ProjectStorage {
    static final int REQUEST_STARTUP = 4602;
    private static final int REQUEST = 4601;
    private static final String READ = Manifest.permission.READ_EXTERNAL_STORAGE;
    private static final String WRITE = Manifest.permission.WRITE_EXTERNAL_STORAGE;

    private static boolean granted(Context c) {
        return c.checkSelfPermission(READ) == PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(WRITE) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressWarnings("deprecation")
    static File projects(Context context) {
        File[] dirs = context.getExternalMediaDirs();
        if (dirs.length == 0 || dirs[0] == null) return null;
        File folder = new File(dirs[0], "Projects");
        if (!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory()) return null;
        return folder.canWrite() ? folder : null;
    }

    @SuppressWarnings("deprecation")
    private static File shared(Context c) {
        if (!granted(c) || !Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState()))
            return null;
        File root = Environment.getExternalStorageDirectory();
        return root.isDirectory() && root.canRead() && root.canWrite() ? root : null;
    }

    static File output(Context context) {
        try { return OutputFolder.ensure(shared(context),projects(context)); }
        catch(SecurityException unavailable) { return null; }
    }

    /** Creates `/storage/emulated/0/AlpineTerm/Output` automatically when permitted, asking once at first launch. */
    static void ensureOnStartup(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (granted(activity)) {
            output(activity);
            return;
        }
        android.content.SharedPreferences p = activity.getSharedPreferences("storage", Context.MODE_PRIVATE);
        if (!p.getBoolean("asked", false)) {
            p.edit().putBoolean("asked", true).apply();
            activity.requestPermissions(new String[]{READ, WRITE}, REQUEST_STARTUP);
        }
    }

    static void addMounts(Context context, List<String> command) {
        File project = projects(context);
        File root = shared(context);
        if (project != null) {
            command.add("-b");
            command.add(project.getAbsolutePath() + ":/mnt/android-projects");
        }
        if (root != null) {
            command.add("-b");
            command.add(root.getAbsolutePath() + ":/sdcard");
        }
        File output = OutputFolder.ensure(root, project);
        OutputFolder.bind(output, command);
    }

    static void addEnvVars(Context context, List<String> command) {
        File project = projects(context);
        File root = shared(context);
        File output = OutputFolder.ensure(root, project);
        if (output != null) command.add("ALPINE_OUTPUT=" + OutputFolder.GUEST);
        if (project != null) command.add("ALPINE_PROJECTS=/mnt/android-projects");
        if (root != null) command.add("ALPINE_SHARED=/sdcard");
    }

    static void addBindings(Context context, List<String> command) {
        addMounts(context, command);
        command.add("/usr/bin/env");
        command.add("-i");
        addEnvVars(context, command);
    }

    static void show(Activity activity) {
        File project = projects(activity);
        boolean enabled = shared(activity) != null;
        String path = project == null ? null : project.getAbsolutePath();
        String text = path == null ? "Project storage is unavailable."
            : "Open this folder in your Android file manager:\n\n" + path
            + "\n\nIn Alpine use ~/storage/projects. Back it up before uninstalling the app.";
        File output=output(activity);
        if(output!=null) text="Output folder\n"+output.getAbsolutePath()
                +"\n\nUse /mnt/output in Alpine or select Output from the chat folder menu. Restart running shells and OpenCode after changing storage access.\n\n"+text;
        text += enabled
            ? "\n\nShared storage is enabled for new shells. Use ~/storage/shared, ~/storage/downloads or ~/storage/documents."
            : "\n\nShared storage lets commands in Alpine read, edit and delete files in Android shared storage. Changes are immediate.";
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity)
            .setTitle("Project storage").setMessage(text)
            .setNegativeButton("Done",null);
        if (path != null || output!=null) dialog.setNeutralButton("Copy path",(d,w) -> {
            if(output!=null && path!=null) {
                new AlertDialog.Builder(activity).setTitle("Copy path").setItems(new String[]{"Output","Projects"},
                        (dialogItem,i)->copy(activity,i==0?output.getAbsolutePath():path)).show();
            } else copy(activity,path!=null?path:output.getAbsolutePath());
        });
        if (enabled || granted(activity)) {
            dialog.setPositiveButton("Permissions",(d,w) -> settings(activity));
        } else {
            dialog.setPositiveButton("Enable",(d,w) -> activity.requestPermissions(new String[]{READ,WRITE},REQUEST));
        }
        dialog.show();
    }

    private static void copy(Activity activity,String path) {
        activity.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Folder",path));
        Toast.makeText(activity,"Path copied",Toast.LENGTH_SHORT).show();
    }

    private static void settings(Activity activity) {
        activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + activity.getPackageName())));
    }

    static void result(Activity activity, int code, Runnable openShell) {
        if (code == REQUEST_STARTUP) {
            if (!activity.isFinishing() && !activity.isDestroyed() && granted(activity)) {
                output(activity);
            }
            return;
        }
        if (code != REQUEST || activity.isFinishing() || activity.isDestroyed()) return;
        if (granted(activity)) {
            output(activity);
            if (openShell != null) openShell.run();
            else Toast.makeText(activity,"Restart the shell to use shared storage",Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(activity).setTitle("Shared storage is off")
            .setMessage("You can still use ~/storage/projects. To enable shared storage later, open app permissions and allow Files and media, then open a new shell.")
            .setNegativeButton("Done",null).setPositiveButton("App settings",(d,w) -> settings(activity)).show();
    }
}
