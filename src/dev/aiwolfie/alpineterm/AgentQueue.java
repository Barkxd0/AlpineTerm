package dev.aiwolfie.alpineterm;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.os.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public final class AgentQueue extends Service {
    private final ExecutorService pool=Executors.newFixedThreadPool(2);
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Map<String,Run> live=new HashMap<>();
    private ProjectBrain store;
    private int lastStart;
    static volatile boolean busy;
    public IBinder onBind(Intent i){return null;}
    public void onCreate(){
        super.onCreate();
        store=ProjectBrain.get(this);
        NotificationChannel channel=new NotificationChannel("agents","Workspace runs",NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        busy=true;
        publish();
    }
    private void publish(){
        startForeground(185,new Notification.Builder(this,"agents").setSmallIcon(R.drawable.terminal_status)
            .setContentTitle("Alpine workspace").setContentText(live.isEmpty()?"Checking queue":live.size()+" active · Open Workspace for progress")
            .setOngoing(true).build());
    }
    public int onStartCommand(Intent intent,int flags,int start){
        lastStart=start;
        if(intent!=null){
            Run r=live.get(intent.getStringExtra("stop"));
            if(r!=null)r.cancel();
        }
        pump();
        return START_NOT_STICKY;
    }
    private void pump(){
        while(live.size()<2 && !pool.isShutdown()){
            try(Cursor c=store.rows("SELECT id,project,prompt,model FROM jobs WHERE state='Ready' ORDER BY id LIMIT 1")){
                if(!c.moveToFirst())break;
                Run r=new Run(c);
                ContentValues v=new ContentValues();
                v.put("state","Running");
                if(store.db().update("jobs",v,"id=? AND state='Ready'",new String[]{r.id})!=1)continue;
                live.put(r.id,r);
                pool.execute(r);
            }
        }
        if(pool.isShutdown())return;
        if(live.isEmpty())stopSelfResult(lastStart);
        else publish();
    }
    public void onDestroy(){
        busy=false;
        store.sql("UPDATE jobs SET state='Draft' WHERE state='Ready'");
        for(Run r:live.values())r.cancel();
        pool.shutdownNow();
        SessionService.scheduleIdle(this);
        super.onDestroy();
    }
    final class Run implements Runnable {
        final String id,project,prompt,model;
        final ChatRunner worker=new ChatRunner();
        volatile boolean cancelled;
        volatile HttpURLConnection http;
        String result="",phase="Starting",error="";
        long updated;
        Run(Cursor c){id=c.getString(0);project=c.getString(1);prompt=c.getString(2);model=c.getString(3);}
        void cancel(){
            cancelled=true;
            worker.stop();
            HttpURLConnection connection=http;
            if(connection!=null)new Thread(connection::disconnect).start();
        }
        synchronized void event(String kind,String text){
            if(cancelled)return;
            if("session".equals(kind))store.sql("UPDATE jobs SET session=? WHERE id=?",text,id);
            if("activity".equals(kind))phase=text;
            if("error".equals(kind))error=text;
            if("reply".equals(kind))result=ContextDigest.clip(result+text+"\n",64000);
            if("tool_card".equals(kind))try{phase=new JSONObject(text).optString("name","Tool");}catch(Exception ignored){}
            if("recovered".equals(kind))try{
                JSONArray rows=new JSONArray(text);
                result="";
                for(int i=0;i<rows.length();i++){
                    JSONArray r=rows.optJSONArray(i);
                    if(r!=null&&"reply".equals(r.optString(0)))result=ContextDigest.clip(result+r.optString(1)+"\n",64000);
                }
            }catch(Exception invalid){error="Could not read recovered report";}
            long now=SystemClock.elapsedRealtime();
            if(now-updated>=1000||"reply".equals(kind)){
                updated=now;
                store.sql("UPDATE jobs SET report=? WHERE id=?",ContextDigest.clip(phase+"\n"+result+("stream".equals(kind)?text:""),66000),id);
            }
        }
        public void run(){
            String work="/root/AlpineRuns/run-"+id;
            boolean local=model.startsWith("ollama:");
            try{
                String text=store.augment(project,prompt);
                if(cancelled)return;
                if(local)ollama(text);
                else {
                    Path root=new File(getFilesDir(),"rootfs/root").toPath();
                    Path folder=Workspace.resolve(root,"AlpineRuns");
                    Files.createDirectories(folder);
                    Files.createDirectory(folder.resolve("run-"+id));
                    if(!cancelled)worker.run(getApplicationContext(),work,"","build",model,text,Collections.emptyList(),true,this::event);
                }
                if(result.trim().isEmpty()&&error.isEmpty())error="No final report received. Inspect the session before retrying.";
            }catch(Exception e){error=e.toString();}
            finally{
                String state=cancelled?"Stopped":error.isEmpty()?"Completed":"Failed";
                try{store.sql("UPDATE jobs SET state=?,report=? WHERE id=?",state,(local?"Local model":work)+"\n"+error+"\n"+result,id);}
                finally{main.post(()->{live.remove(id);pump();});}
            }
        }
        void ollama(String text)throws Exception{
            http=(HttpURLConnection)new URL("http://127.0.0.1:11434/api/generate").openConnection(Proxy.NO_PROXY);
            try{
                http.setInstanceFollowRedirects(false);
                http.setConnectTimeout(5000);http.setReadTimeout(120000);
                http.setRequestMethod("POST");http.setDoOutput(true);
                http.setRequestProperty("Content-Type","application/json");
                JSONObject body=new JSONObject().put("model",model.substring(7)).put("prompt",text).put("stream",true);
                if(cancelled)return;
                try(OutputStream out=http.getOutputStream()){out.write(body.toString().getBytes(StandardCharsets.UTF_8));}
                try(BufferedReader in=new BufferedReader(new InputStreamReader(http.getInputStream(),StandardCharsets.UTF_8))){
                    String line;
                    StringBuilder response=new StringBuilder();
                    while(!cancelled && (line=in.readLine())!=null){
                        JSONObject chunk=new JSONObject(line);
                        if(chunk.has("error"))throw new IOException(chunk.getString("error"));
                        response.append(chunk.optString("response",""));
                        if(response.length()>64000)throw new IOException("Local reply exceeded 64k characters");
                        result=response.toString();
                        event("activity","Generating locally");
                        if(chunk.optBoolean("done"))return;
                    }
                    if(!cancelled)throw new EOFException("Local stream interrupted");
                }
            }finally{http.disconnect();}
        }
    }
}
