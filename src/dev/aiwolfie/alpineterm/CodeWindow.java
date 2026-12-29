package dev.aiwolfie.alpineterm;

import android.app.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

final class CodeWindow {
    static String command(String lang){
        switch(lang.toLowerCase(Locale.ROOT).trim()){
            case "python":case "py":case "python3":return "python3";
            case "js":case "javascript":return "node";
            case "bash":return "bash";
            case "sh":case "shell":return "sh";
            default:return "";
        }
    }
    static void save(Activity a,String lang,String code){
        File root=ProjectStorage.output(a);
        if(root==null){ProjectStorage.show(a);return;}
        String ext=lang.replaceAll("[^a-zA-Z0-9]","").toLowerCase(Locale.ROOT);
        EditText name=new EditText(a);
        name.setText("snippet-"+System.currentTimeMillis()+"."+("python3".equals(command(lang))?"py":ext.isEmpty()?"txt":ext));
        new AlertDialog.Builder(a).setTitle("Save to Output").setView(name).setNegativeButton("Cancel",null)
          .setPositiveButton("Save",(d,w)->{
            String file=name.getText().toString().trim();
            if(file.startsWith(".")||file.contains("/")||file.contains("\\")||file.isEmpty()){
                Toast.makeText(a,"Use a plain filename",1).show();return;
            }
            new Thread(()->{
                String msg;
                try{Files.write(root.toPath().resolve(file),code.getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);
                    msg="Saved "+new File(root,file);}
                catch(Exception e){msg=e.toString();}
                String result=msg;a.runOnUiThread(()->Toast.makeText(a,result,1).show());
            }).start();
          }).show();
    }
    static void show(Activity a,String dir,String lang,String code){
        new CodeWindow(a,dir,lang,code);
    }
    private volatile Process process;
    private volatile boolean cancelled;
    private final Activity a;
    private final String dir,lang;
    private final Dialog window;
    private final TextView output;
    private final Button run;
    private int dp(int x){return Math.round(x*a.getResources().getDisplayMetrics().density);}
    private CodeWindow(Activity a,String dir,String lang,String code){
        this.a=a;this.dir=dir;this.lang=lang;
        window=new Dialog(a);window.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w=window.getWindow();
        w.setBackgroundDrawable(AlpineUi.shape(a,0xff101b28,0xff39516b,20));
        w.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        window.setCanceledOnTouchOutside(false);
        LinearLayout panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dp(12),dp(6),dp(12),dp(8));
        TextView title=new TextView(a);title.setText("⠿  "+(lang.isEmpty()?"Alpine shell":lang)+"   ·   "+dir);
        title.setSingleLine();title.setGravity(Gravity.CENTER_VERTICAL);title.setTextColor(0xff76cffc);
        panel.addView(title,-1,dp(40));
        float[] down=new float[2];
        title.setOnTouchListener((v,e)->{
            WindowManager.LayoutParams p=w.getAttributes();
            if(e.getAction()==0){down[0]=e.getRawX()-p.x;down[1]=e.getRawY()-p.y;}
            if(e.getAction()==2){p.x=Math.round(e.getRawX()-down[0]);p.y=Math.round(e.getRawY()-down[1]);w.setAttributes(p);}
            return true;
        });
        EditText editor=new EditText(a);editor.setText(code);editor.setHint("Enter shell command");
        editor.setTextSize(13);editor.setTextColor(Color.WHITE);editor.setHintTextColor(0xff9bacbe);editor.setTypeface(Typeface.MONOSPACE);
        panel.addView(editor,new LinearLayout.LayoutParams(-1,0,1));
        ScrollView scroll=new ScrollView(a);output=new TextView(a);output.setTextIsSelectable(true);
        output.setTextSize(12);output.setTextColor(0xffbed5ec);output.setTypeface(Typeface.MONOSPACE);
        output.setText("Each run starts in "+dir+". Limit 60 seconds.");scroll.addView(output);
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout row=new LinearLayout(a);
        run=new Button(a);run.setText("Run");
        run.setOnClickListener(v->{
            if(!run.getText().equals("Run")){stop();return;}
            String source=editor.getText().toString();
            if(source.isEmpty())return;
            new AlertDialog.Builder(a).setTitle("Run in Alpine?").setMessage("This code can change files and use the network. Run only code you trust.")
                .setNegativeButton("Cancel",null).setPositiveButton("Run",(d,i)->execute(source)).show();
        });
        Button close=new Button(a);close.setText("Close");close.setOnClickListener(v->window.dismiss());
        row.addView(run,new LinearLayout.LayoutParams(0,-2,1));row.addView(close,new LinearLayout.LayoutParams(0,-2,1));panel.addView(row);
        window.setContentView(panel);window.setOnDismissListener(d->stop());window.show();
        w.setLayout(dp(Math.min(520,a.getResources().getConfiguration().screenWidthDp-20)),dp(Math.min(420,a.getResources().getConfiguration().screenHeightDp-50)));
    }
    private void stop(){cancelled=true;Process p=process;if(p!=null)p.destroyForcibly();}
    private void execute(String code){
        cancelled=false;run.setText("Stop");output.setText("Running…");
        new Thread(()->{
            File src=null,log=null;
            String result;
            try{
                src=File.createTempFile("snippet",".txt",a.getCacheDir());
                log=File.createTempFile("console",".txt",a.getCacheDir());
                Files.write(src.toPath(),code.getBytes(StandardCharsets.UTF_8));
                List<String> cmd=OpenCodePatch.prootPrefix(a);ProjectStorage.addBindings(a,cmd);
                Collections.addAll(cmd,"HOME=/root","PATH=/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin","/bin/sh","-c",
                    "cd \"$1\" || exit 1; ulimit -f 2048; exec \"$2\"","snippet",dir,lang.isEmpty()?"sh":command(lang));
                process=OpenCodePatch.guestBuilder(a,cmd).redirectInput(src).redirectErrorStream(true).redirectOutput(log).start();
                if(cancelled)stop();
                boolean done=process.waitFor(60,TimeUnit.SECONDS);
                if(!done)stop();
                byte[] bytes=new byte[65536];
                try(FileInputStream in=new FileInputStream(log)){
                    int n=in.read(bytes);
                    result=(!done?"Timed out":cancelled?"Stopped":"Exit "+process.exitValue())+"\n"+
                        new String(bytes,0,Math.max(0,n),StandardCharsets.UTF_8)+(log.length()>bytes.length?"\n… output clipped":"");
                }
            }catch(Exception e){result=e.toString();}
            finally{process=null;if(src!=null)src.delete();if(log!=null)log.delete();}
            String text=result;
            a.runOnUiThread(()->{if(window.isShowing()){output.setText(text);run.setText("Run");}});
        },"snippet").start();
    }
}
