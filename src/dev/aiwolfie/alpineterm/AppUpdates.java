package dev.aiwolfie.alpineterm;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.widget.Toast;
import org.json.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;

final class AppUpdates {
    private static final String API="https://api.github.com/repos/Barkxd0/AlpineTerm/releases?per_page=20";
    private static final Handler ui=new Handler(Looper.getMainLooper());
    private static WeakReference<Activity> screen=new WeakReference<>(null);
    private static boolean checking,manual,downloading,waiting;
    private static long retryAfter;
    private static AppUpdates offered;
    private final long version,size;
    private final String tag,url,digest;

    private AppUpdates(long version,String tag,JSONObject asset){
        this.version=version;
        this.tag=tag;
        size=asset.optLong("size");
        url=asset.optString("browser_download_url");
        digest=asset.optString("digest");
    }
    private static boolean active(Activity a){
        return a!=null && !a.isDestroyed() && !a.isFinishing() && a.hasWindowFocus();
    }
    private static void toast(Activity a,String value){
        Toast.makeText(a,value,Toast.LENGTH_LONG).show();
    }
    static void check(Activity a,boolean user){
        screen=new WeakReference<>(a);
        if(waiting){
            waiting=false;
            if(a.getPackageManager().canRequestPackageInstalls() && offered!=null) offered.download(a);
            else toast(a,"Installation permission was not granted.");
            return;
        }
        if(downloading){if(user)toast(a,"Downloading update…");return;}
        if(user)toast(a,"Checking for updates…");
        if(checking){manual|=user;return;}
        SharedPreferences prefs=a.getSharedPreferences("updates",0);
        long now=System.currentTimeMillis();
        if(!user && (SystemClock.elapsedRealtime()<retryAfter ||
                !UpdatePolicy.due(now,prefs.getLong("checked",0))))return;
        checking=true;
        manual=user;
        Context context=a.getApplicationContext();
        new Thread(()->{
            try{
                AppUpdates next=find(context);
                ui.post(()->{
                    checking=false;
                    offered=next;
                    Activity current=screen.get();
                    if(next==null){
                        prefs.edit().putLong("checked",now).apply();
                        if(manual && active(current))toast(current,"You’re up to date.");
                    }else if(active(current)){
                        prefs.edit().putLong("checked",now).apply();
                        next.prompt(current);
                    }
                });
            }catch(Exception e){
                ui.post(()->{
                    checking=false;
                    retryAfter=SystemClock.elapsedRealtime()+900000;
                    Activity current=screen.get();
                    if(manual && active(current))toast(current,"Could not check for updates. Try again later.");
                });
            }
        },"release-check").start();
    }
    private static AppUpdates find(Context context)throws Exception{
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        fetch(API,data,2097152);
        JSONArray releases=new JSONArray(data.toString("UTF-8"));
        long best=context.getPackageManager().getPackageInfo(context.getPackageName(),0).getLongVersionCode();
        boolean known=false;
        AppUpdates result=null;
        for(int i=0;i<releases.length();i++){
            JSONObject release=releases.getJSONObject(i);
            if(release.optBoolean("draft"))continue;
            long code=UpdatePolicy.code(release.optString("body"));
            String tag=release.optString("tag_name");
            JSONArray assets=release.getJSONArray("assets");
            for(int j=0;j<assets.length();j++){
                JSONObject asset=assets.getJSONObject(j);
                if(!"uploaded".equals(asset.optString("state")))continue;
                AppUpdates candidate=new AppUpdates(code,tag,asset);
                if(!UpdatePolicy.valid(tag,asset.optString("name"),candidate.url,candidate.digest,candidate.size))continue;
                if(code==0)throw new IOException("Missing version code");
                known=true;
                if(code>best){best=code;result=candidate;}
            }
        }
        if(!known)throw new IOException("No release metadata");
        return result;
    }
    private static void fetch(String url,OutputStream dest,long limit)throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent","AlpineTerm-Android");
        c.setRequestProperty("Accept-Encoding","identity");
        c.setUseCaches(false);
        try{
            if(c.getResponseCode()!=200 || !"https".equals(c.getURL().getProtocol()))throw new IOException();
            try(InputStream in=c.getInputStream()){
                byte[] bytes=new byte[32768];
                int n;
                while((n=in.read(bytes))!=-1){
                    if((limit-=n)<0)throw new IOException("Oversized response");
                    dest.write(bytes,0,n);
                }
            }
        }finally{c.disconnect();}
    }
    private void prompt(Activity a){
        new AlertDialog.Builder(a).setTitle("Update available")
            .setMessage("Download Alpine Terminal "+tag+" ("+String.format(Locale.ROOT,"%.1f MB",size/1048576.0)+")? Save your work first. Android will ask you to confirm installation.")
            .setNegativeButton("Later",null).setPositiveButton("Update",(d,i)->{
                if(a.getPackageManager().canRequestPackageInstalls()){download(a);return;}
                try{
                    waiting=true;
                    a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:"+a.getPackageName())));
                }catch(ActivityNotFoundException | SecurityException e){
                    waiting=false;
                    toast(a,"Android could not open installation settings.");
                }
            }).show();
    }
    private void download(Activity a){
        if(downloading)return;
        downloading=true;
        toast(a,"Downloading and verifying update…");
        Context context=a.getApplicationContext();
        new Thread(()->{
            File temp=new File(context.getCacheDir(),"update-part.apk");
            try{
                MessageDigest sha=MessageDigest.getInstance("SHA-256");
                try(OutputStream out=new java.security.DigestOutputStream(new FileOutputStream(temp),sha)){
                    fetch(url,out,size);
                }
                String hash=String.format(Locale.ROOT,"sha256:%064x",new java.math.BigInteger(1,sha.digest()));
                if(temp.length()!=size || !hash.equals(digest))throw new IOException();
                PackageManager pm=context.getPackageManager();
                PackageInfo installed=pm.getPackageInfo(context.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
                PackageInfo next=pm.getPackageArchiveInfo(temp.getPath(),PackageManager.GET_SIGNING_CERTIFICATES);
                if(next==null || !installed.packageName.equals(next.packageName) ||
                        next.getLongVersionCode()!=version || version<=installed.getLongVersionCode() ||
                        next.signingInfo==null || installed.signingInfo==null ||
                        !Arrays.equals(installed.signingInfo.getApkContentsSigners(),next.signingInfo.getApkContentsSigners()))
                    throw new IOException("Invalid package");
                if(!temp.renameTo(UpdateFile.apk(context)))throw new IOException();
                ui.post(()->{
                    downloading=false;
                    Activity current=screen.get();
                    if(!active(current)){
                        context.getSharedPreferences("updates",0).edit().remove("checked").apply();
                        return;
                    }
                    try{
                        current.startActivity(new Intent(Intent.ACTION_VIEW)
                            .setDataAndType(UpdateFile.URI,UpdateFile.MIME)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                    }catch(ActivityNotFoundException | SecurityException e){
                        toast(current,"Android could not open the package installer.");
                    }
                });
            }catch(Exception e){
                temp.delete();
                ui.post(()->{
                    downloading=false;
                    Activity current=screen.get();
                    if(active(current))toast(current,"Update download or verification failed. Try again later.");
                });
            }
        },"release-download").start();
    }
}
