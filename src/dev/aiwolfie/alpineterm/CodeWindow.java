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
    static void show(Activity a,String dir,String lang,String code){
        show(a,dir,lang,code,new ChatTheme.Colors(ChatTheme.RIDGE,false));
    }
    static void show(Activity a,String dir,String lang,String code,ChatTheme.Colors colors){
        new CodeWindow(a,dir,lang,code,colors);
    }
    private volatile Process process;
    private volatile boolean cancelled;
    private final Activity a;
    private final String dir,lang;
    private final ChatTheme.Colors colors;
    private final Dialog window;
    private final TextView output,status;
    private final Button run;
    private final EditText editor;
    private final ScrollView body;
    private boolean running;
    private long started;
    private int dp(int x){return AlpineUi.dp(a,x);}

    private TextView label(String value,int size,int color){
        TextView t=PhoneUi.regular(new TextView(a));
        t.setText(value);
        PhoneUi.size(t,size);
        t.setTextColor(color);
        return t;
    }
    private Button action(String text){
        Button btn=new Button(a);
        btn.setAllCaps(false);
        btn.setText(text);
        PhoneUi.bold(btn);
        PhoneUi.size(btn,13);
        btn.setMinWidth(0);
        btn.setMinimumWidth(0);
        btn.setPadding(dp(10),0,dp(10),0);
        btn.setGravity(Gravity.CENTER);
        btn.setTextColor(colors.ink);
        btn.setBackground(AlpineUi.ripple(a,AlpineUi.shape(a,colors.row,colors.rowBorder,15),15));
        return btn;
    }
    private void runStyle(boolean active){
        running=active;
        int fill=active?(colors.light?0xffb52636:0xffff9399):colors.accent;
        run.setText(active?"Stop":"Run");
        run.setTextColor(colors.onAccent);
        run.setBackground(AlpineUi.ripple(a,AlpineUi.shape(a,fill,0,15),15));
        android.graphics.drawable.Drawable glyph=a.getDrawable(active?R.drawable.vs_stop:R.drawable.chat_play).mutate();
        glyph.setTint(colors.onAccent);
        glyph.setBounds(0,0,dp(17),dp(17));
        android.text.SpannableString span=new android.text.SpannableString(active?"  Stop":"  Run");
        span.setSpan(new android.text.style.ImageSpan(glyph,android.text.style.ImageSpan.ALIGN_BASELINE),0,1,0);
        run.setText(span);
        run.setContentDescription(active?"Stop command":"Run command");
    }
    private CodeWindow(Activity a,String dir,String lang,String code,ChatTheme.Colors colors){
        this.a=a;this.dir=dir;this.lang=lang;this.colors=colors;
        boolean phone=PhoneUi.phone(a);
        window=new Dialog(a);
        window.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w=window.getWindow();
        w.setBackgroundDrawable(AlpineUi.shape(a,colors.sheet,colors.rowBorder,22));
        if(phone){
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(.45f);
        }else{
            w.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                |WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        window.setCanceledOnTouchOutside(false);
        LinearLayout panel=new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16),dp(14),dp(16),dp(16));
        panel.setFocusableInTouchMode(true);
        LinearLayout head=new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon=new ImageView(a);
        icon.setImageResource(R.drawable.terminal_status);
        icon.setColorFilter(colors.accent);
        icon.setPadding(dp(9),dp(9),dp(9),dp(9));
        icon.setBackground(AlpineUi.shape(a,colors.selectedRow,0,12));
        head.addView(icon,dp(36),dp(36));
        LinearLayout titles=new LinearLayout(a);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(10),0,0,0);
        TextView title=label(lang.isEmpty()?"Alpine shell":"Run "+command(lang),16,colors.ink);
        PhoneUi.bold(title);
        titles.addView(title,-1,-2);
        TextView path=label(dir,11,colors.muted);
        path.setSingleLine();
        path.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        path.setTooltipText(dir);
        titles.addView(path,-1,-2);
        head.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
        panel.addView(head,-1,-2);
        if(!phone) {
            float[] down=new float[2];
            head.setOnTouchListener((v,e)->{
                WindowManager.LayoutParams p=w.getAttributes();
                if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
                    down[0]=e.getRawX()-p.x;down[1]=e.getRawY()-p.y;
                }else if(e.getActionMasked()==MotionEvent.ACTION_MOVE){
                    p.x=Math.round(e.getRawX()-down[0]);p.y=Math.round(e.getRawY()-down[1]);
                    w.setAttributes(p);
                }
                return true;
            });
        }
        body=new ScrollView(a);
        LinearLayout content=new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0,dp(14),0,dp(12));
        editor=new EditText(a);
        editor.setHint(lang.isEmpty()?"Enter a command":"Enter code");
        editor.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                |android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                |android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        editor.setGravity(Gravity.TOP|Gravity.START);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setTextColor(colors.ink);
        editor.setHintTextColor(colors.muted);
        PhoneUi.size(editor,13);
        editor.setBackground(AlpineUi.shape(a,colors.code,colors.border,14));
        editor.setPadding(dp(12),dp(14),dp(12),dp(14));
        editor.setMinLines(1);
        editor.setMaxLines(phone?7:11);
        editor.setVerticalScrollBarEnabled(true);
        editor.setText(code);
        editor.setSelection(0);
        content.addView(editor,-1,-2);
        output=label("",12,colors.ink);
        output.setTextIsSelectable(true);
        output.setTypeface(Typeface.MONOSPACE);
        output.setBackground(AlpineUi.shape(a,colors.code,colors.rowBorder,14));
        output.setPadding(dp(12),dp(12),dp(12),dp(12));
        output.setVisibility(View.GONE);
        LinearLayout.LayoutParams op=new LinearLayout.LayoutParams(-1,-2);
        op.topMargin=dp(10);
        content.addView(output,op);
        body.addView(content,-1,-2);
        // Shrink just the scrollable region when the keyboard limits dialog height.
        panel.addView(body,new LinearLayout.LayoutParams(-1,-2,1));
        status=label("Ready  ·  60s limit",11,colors.muted);
        status.setPadding(dp(2),0,0,dp(10));
        panel.addView(status,-1,-2);
        LinearLayout row=new LinearLayout(a);
        row.setBaselineAligned(false);
        Button close=action("Close");
        close.setOnClickListener(v->window.dismiss());
        row.addView(close,new LinearLayout.LayoutParams(0,dp(48),1));
        row.addView(new Space(a),dp(10),1);
        run=action("Run");
        runStyle(false);
        run.setOnClickListener(v->{
            if(running){stop();return;}
            String source=editor.getText().toString();
            if(source.trim().isEmpty()){editor.requestFocus();editor.setError("Enter code first");return;}
            a.getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(editor.getWindowToken(),0);
            new AlertDialog.Builder(a).setTitle("Run in Alpine?").setMessage("This code can change files and use the network. Run only code you trust.")
                .setNegativeButton("Cancel",null).setPositiveButton("Run",(d,i)->execute(source)).show();
        });
        row.addView(run,new LinearLayout.LayoutParams(0,dp(48),1));
        panel.addView(row,-1,-2);
        window.setContentView(panel);
        window.setOnDismissListener(d->{status.removeCallbacks(tick);stop();});
        window.show();
        w.setLayout(dp(Math.min(520,a.getResources().getConfiguration().screenWidthDp-24)),
                WindowManager.LayoutParams.WRAP_CONTENT);
    }
    private final Runnable tick=new Runnable(){
        public void run(){
            if(!running || !window.isShowing())return;
            long seconds=(android.os.SystemClock.elapsedRealtime()-started)/1000;
            status.setText(cancelled?"Stopping…":"Running  ·  "+seconds+"s / 60s");
            status.postDelayed(this,1000);
        }
    };
    private void stop(){cancelled=true;Process p=process;if(p!=null)p.destroyForcibly();}
    private void execute(String code){
        cancelled=false;
        runStyle(true);
        editor.setEnabled(false);
        output.setVisibility(View.GONE);
        status.setTextColor(colors.accent);
        started=android.os.SystemClock.elapsedRealtime();
        tick.run();
        new Thread(()->{
            File src=null,log=null;
            String result;
            String outcome="Failed";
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
                    outcome=!done?"Timed out":cancelled?"Stopped":"Exit "+process.exitValue();
                    result=new String(bytes,0,Math.max(0,n),StandardCharsets.UTF_8)+(log.length()>bytes.length?"\n… output clipped":"");
                }
            }catch(Exception e){result=e.toString();}
            finally{process=null;if(src!=null)src.delete();if(log!=null)log.delete();}
            String text=result, summary=outcome;
            a.runOnUiThread(()->{
                if(!window.isShowing())return;
                status.removeCallbacks(tick);
                editor.setEnabled(true);
                runStyle(false);
                long elapsed=android.os.SystemClock.elapsedRealtime()-started;
                status.setText(summary+"  ·  "+String.format(Locale.ROOT,"%.1fs",elapsed/1000.0));
                status.setTextColor("Exit 0".equals(summary)?colors.accent:
                        "Stopped".equals(summary)?colors.muted:colors.light?0xffad2332:0xffff9da3);
                output.setText(text.isEmpty()?"No output":text);
                output.setVisibility(View.VISIBLE);
                body.post(()->body.scrollTo(0,Math.max(0,output.getTop()-dp(10))));
            });
        },"snippet").start();
    }
}
