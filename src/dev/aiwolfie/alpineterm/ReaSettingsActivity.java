package dev.aiwolfie.alpineterm;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;
import static dev.aiwolfie.alpineterm.AlpineUi.*;

public final class ReaSettingsActivity extends Activity {
    static final String COMMAND="node /opt/alpine-online/rea-bridge.cjs";
    private static final String INSTALL="/bin/sh /opt/alpine-online/rea-install.sh";
    private static final String STATUS="for t in node npm rea java apktool; do "
            +"if command -v $t >/dev/null; then printf '%s   ' $t; "
            +"case $t in java) java -version 2>&1 | head -1;; *) $t --version;; esac; "
            +"else echo \"$t   missing\"; fi; done";
    private static final ExecutorService jobs=Executors.newSingleThreadExecutor();
    private static final ScheduledExecutorService timers=Executors.newSingleThreadScheduledExecutor();
    private final List<View> controls=new ArrayList<>();
    private TextView state,report,connection,disconnect,logAction;
    private LinearLayout setupActions;
    private ScrollView page;
    private final ServerStatus servers=new ServerStatus();
    private Job lastFinished;
    private void refreshConnection(){
        servers.read(this,(count,enabled)->{
            connection.setText(enabled?"Enabled in OpenCode":"Not enabled in OpenCode");
            connection.setTextColor(enabled?GREEN:MUTED);
            disconnect.setVisibility(enabled?View.VISIBLE:View.GONE);
        });
    }
    static String activeStage(){
        Job job=current;
        if(job==null || job.done)return null;
        synchronized(job.progress){
            int percent=job.progress.percent();
            return job.progress.stage()+(percent<0?"":"  ·  "+percent+"%");
        }
    }
    private Switch androidTools,builds,nativeTools,lazy;
    private SharedPreferences prefs;
    private static final class Job {
        final SetupProgress progress;
        final long started=android.os.SystemClock.elapsedRealtime();
        String summary,detail;
        final boolean checkingTools;
        volatile boolean done;
        Job(String title,boolean checkingTools){progress=new SetupProgress(title);this.checkingTools=checkingTools;}
    }
    private static Job current;
    private ProgressBar meter;
    private TextView terminal,phase,transfer;
    private ProgressBar terminalMeter;
    private ScrollView console;
    private Dialog dialog;
    private long rendered=-1;
    private final android.os.Handler ui=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable tick=this::render;

    static void open(Activity a){a.startActivity(new Intent(a,ReaSettingsActivity.class));}
    private int px(int n){return dp(this,n);}
    private TextView line(LinearLayout parent,String text,int size,int color){
        TextView v=label(this,text,size,color);
        v.setPadding(0,px(5),0,px(5));
        parent.addView(v,-1,-2);
        return v;
    }
    private LinearLayout section(LinearLayout parent,int number,String title){
        LinearLayout c=card(this);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=px(12);
        parent.addView(c,lp);
        LinearLayout heading=new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView step=label(this,Integer.toString(number),13,ICE);
        step.setGravity(Gravity.CENTER);
        step.setBackground(shape(this,0xff18383a,0,10));
        heading.addView(step,px(30),px(30));
        TextView name=label(this,title,16,INK);
        name.setAccessibilityHeading(true);
        PhoneUi.bold(name);
        name.setPadding(px(10),px(6),0,px(6));
        heading.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        c.addView(heading,-1,-2);
        return c;
    }
    private TextView button(LinearLayout c,String name,boolean primary,Runnable click){
        TextView b=primary?primaryButton(this,name):secondaryButton(this,name,ICE);
        b.setMinHeight(px(48));
        b.setOnClickListener(v->click.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=px(7);
        c.addView(b,lp);
        controls.add(b);
        return b;
    }
    private Switch choice(LinearLayout c,String title,String key,boolean def){
        Switch s=new Switch(this);
        s.setText(title);s.setTextColor(INK);PhoneUi.size(s,14);
        s.setMinHeight(px(48));s.setChecked(prefs.getBoolean(key,def));
        s.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean(key,on).apply());
        styleSwitch(s);
        s.setSwitchPadding(px(12));
        c.addView(s,-1,-2);return s;
    }
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        prefs=getSharedPreferences("rea_setup",0);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        setContentView(root);
        LinearLayout header=new LinearLayout(this);
        header.setBackgroundColor(SURFACE);
        header.setPadding(px(6),px(4),px(10),px(4));
        header.setGravity(Gravity.CENTER_VERTICAL);
        Controls.addBack(this,header);
        TextView title=label(this,"REA setup",PhoneUi.phone(this)?17:19,INK);
        title.setAccessibilityHeading(true);
        title.setPadding(px(6),0,0,0);
        PhoneUi.bold(title);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton logs=new ImageButton(this);
        logs.setImageResource(R.drawable.terminal_status);
        logs.setColorFilter(ICE);
        logs.setPadding(px(13),px(13),px(13),px(13));
        logs.setBackground(ripple(this,shape(this,CARD,BORDER,14),14));
        logs.setContentDescription("View setup terminal");
        logs.setTooltipText("View setup terminal");
        logs.setOnClickListener(v->showTerminal());
        header.addView(logs,px(48),px(48));
        root.addView(header,-1,-2);
        root.addView(hairline(this,0));
        page=new ScrollView(this);
        LinearLayout list=readingColumn(this,680,14);
        list.setPadding(px(14),0,px(14),px(32));
        page.addView(list,-1,-2);
        root.addView(page,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout setup=section(list,1,"Install REA");
        line(setup,"Setup downloads REA and its dependencies into Alpine. Java and Apktool are optional.",13,MUTED);
        LinearLayout progressBox=card(this);
        progressBox.setBackground(shape(this,FIELD,BORDER,12));
        progressBox.setPadding(px(12),px(6),px(12),px(6));
        LinearLayout.LayoutParams progressParams=new LinearLayout.LayoutParams(-1,-2);
        progressParams.topMargin=px(6);
        setup.addView(progressBox,progressParams);
        state=line(progressBox,"Checking installation…",14,ICE);
        PhoneUi.bold(state);
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        meter=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        meter.setMax(100);
        meter.setProgressTintList(android.content.res.ColorStateList.valueOf(ICE));
        meter.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(ICE));
        progressBox.addView(meter,-1,px(14));
        report=line(progressBox,"",12,MUTED);
        report.setTextIsSelectable(true);
        logAction=secondaryButton(this,"View live log",ICE);
        logAction.setMinHeight(px(48));
        logAction.setOnClickListener(v->showTerminal());
        progressBox.addView(logAction,-1,-2);
        setupActions=new LinearLayout(this);
        setupActions.setOrientation(LinearLayout.VERTICAL);
        setup.addView(setupActions,-1,-2);
        button(setupActions,"Install or repair REA 7.2.0",true,()->run(INSTALL,false));
        button(setupActions,"Install optional Java and Apktool",false,()->run(StoreActivity.presetScript("apktool"),false));
        button(setupActions,"Refresh versions",false,()->run(STATUS,false));
        LinearLayout tools=section(list,2,"Choose inspection tools");
        androidTools=choice(tools,"Android packages and resources","android",true);
        builds=choice(tools,"Flutter and Gradle metadata","builds",false);
        nativeTools=choice(tools,"ELF notes and dependencies","native",false);
        lazy=choice(tools,"Load tool details on demand","lazy",true);
        line(tools,"OpenCode loads tool descriptions when needed. Turn this off to list every selected tool upfront.",13,MUTED);
        button(tools,"Check selected tools",false,()->run(COMMAND+" --check",false));
        LinearLayout agent=section(list,3,"OpenCode");
        connection=line(agent,"Checking OpenCode…",13,MUTED);
        line(agent,"Applying these choices replaces the existing REA configuration and may restart OpenCode. Finish active chats first.",13,MUTED);
        button(agent,"Apply to OpenCode",true,()->run(COMMAND+" --check",true));
        disconnect=button(agent,"Disable REA",false,()->run("",false));
        disconnect.setVisibility(View.GONE);
        if(current==null)run(STATUS,false);
    }
    private String groups(){
        ArrayList<String> names=new ArrayList<>();
        if(androidTools.isChecked())names.add("android");
        if(builds.isChecked())names.add("builds");
        if(nativeTools.isChecked())names.add("native");
        return String.join(",",names);
    }
    @Override protected void onStart(){super.onStart();if(current!=null && (!current.done || current==lastFinished))refreshConnection();render();}
    @Override protected void onStop(){servers.cancel();ui.removeCallbacks(tick);super.onStop();}
    @Override protected void onDestroy(){if(dialog!=null)dialog.dismiss();super.onDestroy();}

    private void action(LinearLayout bar,int icon,String name,Runnable click){
        ImageButton button=new ImageButton(this);
        button.setImageResource(icon);
        button.setColorFilter(ICE);
        button.setContentDescription(name);
        button.setTooltipText(name);
        button.setBackground(ripple(this,shape(this,CARD,CARD,12),12));
        button.setPadding(px(14),px(14),px(14),px(14));
        button.setOnClickListener(v->click.run());
        bar.addView(button,px(48),px(48));
    }

    private void showTerminal(){
        if(dialog!=null)return;
        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(shape(this,CARD,BORDER_FROST,18));
        panel.setClipToOutline(true);
        panel.setPadding(px(1),px(1),px(1),px(1));
        LinearLayout bar=new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(px(14),0,px(4),0);
        TextView title=label(this,"Setup log",15,INK);
        PhoneUi.bold(title);
        bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        action(bar,R.drawable.ui_copy,"Copy log",()->{
            ClipboardManager clipboard=getSystemService(ClipboardManager.class);
            clipboard.setPrimaryClip(ClipData.newPlainText("REA setup",terminal.getText()));
            if(android.os.Build.VERSION.SDK_INT<33)Toast.makeText(this,"Log copied",Toast.LENGTH_SHORT).show();
        });
        action(bar,R.drawable.key_down,"Jump to latest",()->console.fullScroll(View.FOCUS_DOWN));
        action(bar,R.drawable.close,"Close",()->dialog.dismiss());
        panel.addView(bar,-1,-2);
        phase=label(this,"",13,ICE);
        phase.setPadding(px(14),0,px(14),px(4));
        panel.addView(phase,-1,-2);
        transfer=label(this,"",12,MUTED);
        transfer.setPadding(px(14),0,px(14),px(4));
        panel.addView(transfer,-1,-2);
        terminalMeter=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        terminalMeter.setProgressTintList(android.content.res.ColorStateList.valueOf(ICE));
        terminalMeter.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(ICE));
        panel.addView(terminalMeter,-1,px(12));
        console=new ScrollView(this);
        console.setBackgroundColor(BG);
        terminal=label(this,"",12,INK);
        terminal.setTypeface(android.graphics.Typeface.MONOSPACE);
        terminal.setLineSpacing(px(3),1);
        terminal.setTextIsSelectable(true);
        terminal.setPadding(px(14),px(12),px(14),px(16));
        console.addView(terminal,-1,-2);
        panel.addView(console,new LinearLayout.LayoutParams(-1,0,1));
        dialog=new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(panel);
        Window window=dialog.getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        dialog.show();
        android.util.DisplayMetrics dm=getResources().getDisplayMetrics();
        window.setLayout(Math.min(dm.widthPixels-px(24),px(720)),Math.min(dm.heightPixels-px(48),px(620)));
        dialog.setOnDismissListener(d->{dialog=null;terminal=null;console=null;phase=null;transfer=null;terminalMeter=null;});
        rendered=-1;
        render();
    }

    private void updateMeter(ProgressBar bar,boolean done,int pct){
        bar.setVisibility(done?View.GONE:View.VISIBLE);
        if(done)return;
        bar.setIndeterminate(pct<0);
        if(pct>=0 && bar.getProgress()!=pct)bar.setProgress(pct,true);
    }

    private void render(){
        ui.removeCallbacks(tick);
        Job job=current;
        if(job==null)return;
        boolean done=job.done;
        int pct;
        String stage,metrics;
        synchronized(job.progress){
            pct=job.progress.percent();
            stage=job.progress.stage();
            metrics=job.progress.metrics();
        }
        long elapsed=(android.os.SystemClock.elapsedRealtime()-job.started)/1000;
        String details=(metrics.isEmpty()?"":metrics+"  ·  ")+String.format(Locale.ROOT,"%d:%02d elapsed",elapsed/60,elapsed%60);
        updateMeter(meter,done,pct);
        if(terminal!=null){
            phase.setText(done?job.summary:stage);
            phase.setTextColor(done && "Setup failed".equals(job.summary)?ERR:ICE);
            transfer.setVisibility(done?View.GONE:View.VISIBLE);
            if(!details.contentEquals(transfer.getText()))transfer.setText(details);
            updateMeter(terminalMeter,done,pct);
        }
        setupActions.setVisibility(done?View.VISIBLE:View.GONE);
        logAction.setVisibility(done?View.GONE:View.VISIBLE);
        for(View v:controls)if(v.isEnabled()!=done){
            v.setEnabled(done);
            v.setAlpha(done?1f:.72f);
        }
        boolean editable=done || !job.checkingTools;
        if(androidTools.isEnabled()!=editable){
            androidTools.setEnabled(editable);
            builds.setEnabled(editable);
            nativeTools.setEnabled(editable);
            lazy.setEnabled(editable);
        }
        state.setTextColor(done?("Setup failed".equals(job.summary)?ERR:GREEN):ICE);
        if(done){
            state.setText(job.summary);
            report.setText(job.detail);
            report.setVisibility(job.detail.isEmpty()?View.GONE:View.VISIBLE);
            if(lastFinished!=job){lastFinished=job;refreshConnection();}
        }else{
            report.setVisibility(View.VISIBLE);
            if(!stage.contentEquals(state.getText()))state.setText(stage);
            if(!details.contentEquals(report.getText()))report.setText(details);
            ui.postDelayed(tick,250);
        }
        if(terminal!=null && rendered!=job.progress.revision()){
            rendered=job.progress.revision();
            boolean follow=!console.canScrollVertically(1);
            terminal.setText(job.progress.output());
            if(follow)console.post(()->{if(console!=null)console.fullScroll(View.FOCUS_DOWN);});
        }
    }

    private void run(String script,boolean apply){
        if(current!=null&&!current.done)return;
        String groups=groups(),mode=lazy.isChecked()?"lazy":"direct";
        if(script.startsWith(COMMAND)&&groups.isEmpty()){
            Toast.makeText(this,"Select at least one tool group.",Toast.LENGTH_LONG).show();return;
        }
        String title=script.isEmpty()?"Disabling REA":script.equals(STATUS)?"Checking installed versions":
                script.equals(INSTALL)?"Preparing REA":script.startsWith(COMMAND)?"Checking the MCP connection":"Installing Java and curl";
        Job job=new Job(title,script.startsWith(COMMAND));
        current=job;
        rendered=-1;
        render();
        if(!script.equals(STATUS))page.post(()->page.smoothScrollTo(0,0));
        Context app=getApplicationContext();
        jobs.execute(()->perform(app,job,script,apply,groups,mode));
    }

    private static void perform(Context app,Job job,String script,boolean apply,String groups,String mode){
        String output="",error=null;
        try{
            if(script.isEmpty())error=AlpineMcpServer.setServerEnabled(app,"rea",false);
            else{
                output=execute(app,job.progress,script,groups,mode);
                if(apply)error=AlpineMcpServer.saveCustomServer(app,"rea",false,COMMAND,
                        new JSONObject().put("REA_GROUPS",groups).put("REA_MODE",mode));
            }
        }catch(Exception e){error=e.toString();}
        job.summary=error!=null?"Setup failed":apply?"OpenCode settings saved":script.isEmpty()?"REA disabled":
                script.equals(STATUS)?"Installed versions":script.startsWith(COMMAND)?"Tool check passed":"Installation complete";
        job.detail=error!=null?error+"  ·  Open the terminal for details":
                (script.equals(STATUS)||script.startsWith(COMMAND))?output.trim():"";
        if(error!=null)job.progress.accept(error);
        job.progress.accept(job.summary);
        job.done=true;
    }

    private static String execute(Context app,SetupProgress progress,String script,String groups,String mode)throws Exception{
        if(!new File(app.getFilesDir(),"rootfs/.alpterm-rootfs").exists())throw new IOException("Open the Alpine terminal once to finish setup.");
        ProcessBuilder pb=AlpineSession.buildProcess(app);
        List<String> cmd=pb.command();
        cmd.remove(0);
        cmd.subList(cmd.indexOf("/bin/sh"),cmd.size()).clear();
        Collections.addAll(cmd,"REA_GROUPS="+groups,"REA_MODE="+mode,"/bin/sh","-c",script);
        Process child=pb.start();
        ScheduledFuture<?> stop=timers.schedule(()->child.destroyForcibly(),script.equals(STATUS)||script.startsWith(COMMAND)?65:600,TimeUnit.SECONDS);
        StringBuilder log=new StringBuilder();
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(child.getInputStream()))){
            child.getOutputStream().close();
            String line;
            while((line=reader.readLine())!=null){
                progress.accept(line);
                log.append(line).append('\n');
                if(log.length()>2400)log.delete(0,log.length()-2400);
            }
            int result=child.waitFor();
            if(result!=0)throw new IOException(stop.isDone()?"Setup timed out.":("Command exited with code "+result));
            return log.toString();
        }finally{stop.cancel(false);if(child.isAlive())child.destroyForcibly();}
    }
}
