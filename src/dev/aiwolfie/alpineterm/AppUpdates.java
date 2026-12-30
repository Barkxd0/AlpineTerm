package dev.aiwolfie.alpineterm;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.widget.*;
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
    private static WeakReference<AlertDialog> popup=new WeakReference<>(null);
    private static WeakReference<Runnable> renderer=new WeakReference<>(null);
    private static boolean ready,hidden;
    private static int percent;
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
            if(a.getPackageManager().canRequestPackageInstalls() && offered!=null) offered.install(a);
            else toast(a,"Installation permission was not granted.");
            return;
        }
        if(ready && UpdateFile.apk(a).length()!=offered.size)ready=false;
        if(downloading || ready){
            if(user)hidden=false;
            if(!hidden)offered.showProgress(a);
            return;
        }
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
        fetch(API,data,2097152,null);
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
                if(code==0)continue; // An incomplete release must not hide other valid updates.
                known=true;
                if(code>best){best=code;result=candidate;}
            }
        }
        if(!known)throw new IOException("No release metadata");
        return result;
    }
    private static void fetch(String url,OutputStream dest,long limit,java.util.function.IntConsumer progress)throws Exception{
        long total=limit;
        int last=0;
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
                    if(progress!=null){
                        int value=UpdatePolicy.percent(total-limit,total);
                        if(value!=last){last=value;progress.accept(value);}
                    }
                }
            }
        }finally{c.disconnect();}
    }
    private void prompt(Activity a){
        new AlertDialog.Builder(a).setTitle("Update available")
            .setMessage("Download Alpine Terminal "+tag+" ("+String.format(Locale.ROOT,"%.1f MB",size/1048576.0)+")? Save your work before installing. Android will ask you to confirm.")
            .setNegativeButton("Later",null)
            .setPositiveButton("Download",(d,i)->download(a)).show();
    }
    private void install(Activity a){
        if(!ready || UpdateFile.apk(a).length()!=size){
            ready=false;
            toast(a,"The download is missing. Check for updates to download it again.");
            return;
        }
        try{
            if(!a.getPackageManager().canRequestPackageInstalls()){
                waiting=true;
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:"+a.getPackageName())));
                return;
            }
            a.startActivity(new Intent(Intent.ACTION_VIEW)
                .setDataAndType(UpdateFile.URI,UpdateFile.MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            hidden=true;
            AlertDialog d=popup.get();
            if(d!=null)d.dismiss();
        }catch(ActivityNotFoundException | SecurityException e){
            waiting=false;
            toast(a,"Android could not open the package installer.");
        }
    }
    private void showProgress(Activity a){
        AlertDialog old=popup.get();
        if(old!=null && old.isShowing()){
            if(old.getOwnerActivity()==a)return;
            old.dismiss();
        }
        LinearLayout body=new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad=AlpineUi.dp(a,22);
        body.setPadding(pad,pad/2,pad,pad/2);
        TextView status=AlpineUi.label(a,"",14,AlpineUi.INK);
        ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(AlpineUi.ICE));
        body.addView(status,-1,-2);
        body.addView(bar,-1,AlpineUi.dp(a,24));
        AlertDialog d=new AlertDialog.Builder(a).setTitle("Alpine Terminal "+tag)
            .setView(body).setPositiveButton("Install",null)
            .setNegativeButton("Hide",(dialog,i)->hidden=true).create();
        d.setOwnerActivity(a);
        d.setOnCancelListener(dialog->hidden=true);
        d.show();
        popup=new WeakReference<>(d);
        Runnable render=()->{
            bar.setProgress(percent);
            status.setText(ready?"100% · Ready to install":
                percent==100?"100% · Verifying update…":"Downloading · "+percent+"%");
            d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(ready);
            d.getButton(AlertDialog.BUTTON_NEGATIVE).setText(ready?"Later":"Hide");
        };
        d.setOnDismissListener(dialog->{
            if(renderer.get()==render)renderer.clear();
        });
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->install(a));
        renderer=new WeakReference<>(render);
        render.run();
    }
    private static void updateProgress(int value){
        percent=value;
        AlertDialog d=popup.get();
        Runnable render=renderer.get();
        if(d!=null && d.isShowing() && render!=null)render.run();
    }
    private void download(Activity a){
        if(downloading || ready)return;
        offered=this;
        downloading=true;
        percent=0;
        hidden=false;
        showProgress(a);
        Context context=a.getApplicationContext();
        new Thread(()->{
            File temp=new File(context.getCacheDir(),"update-part.apk");
            try{
                MessageDigest sha=MessageDigest.getInstance("SHA-256");
                try(OutputStream out=new java.security.DigestOutputStream(new FileOutputStream(temp),sha)){
                    fetch(url,out,size,value->ui.post(()->updateProgress(value)));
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
                    ready=true;
                    updateProgress(100);
                    Activity current=screen.get();
                    hidden=false;
                    if(active(current))showProgress(current);
                });
            }catch(Exception e){
                temp.delete();
                ui.post(()->{
                    downloading=false;
                    Activity current=screen.get();
                    AlertDialog d=popup.get();
                    if(d!=null)d.dismiss();
                    if(current!=null && !current.isDestroyed())
                        toast(current,"Couldn’t download or verify the update. Try again later.");
                });
            }
        },"release-download").start();
    }
}
