package dev.aiwolfie.alpineterm;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.widget.*;

/** Last explicit package operation. Catalog scans never replace its output. */
final class PackageLog {
    private static final int LIMIT=65536, BLUE=0xff80d6ff, PANEL=0xff112538;
    private static final java.util.regex.Pattern PROGRESS=java.util.regex.Pattern.compile(
        "([0-9]+)/([0-9]+) ([a-zA-Z_-]+)");
    private String previousProgress="";
    private final Activity owner;
    private final TextView latest;
    private final ImageButton icon;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final StringBuilder buffer=new StringBuilder();
    private final Runnable redraw=this::render;
    private String state="Ready", last="";
    private int color=BLUE;
    private boolean clipped,scheduled,closed;
    private Dialog dialog;
    private TextView output,badge,copy;
    private ScrollView scroll;

    PackageLog(Activity owner,TextView latest,ImageButton icon){
        this.owner=owner;
        this.latest=latest;
        this.icon=icon;
        icon.setContentDescription("Package terminal");
        icon.setTooltipText("Package terminal");
        icon.setImageResource(R.drawable.terminal_status);
        icon.setColorFilter(BLUE);
        Controls.button(icon,PANEL,14);
        icon.setOnClickListener(v->show());
        latest.setOnClickListener(v->show());
    }

    synchronized void begin(String[] args){
        buffer.setLength(0);
        clipped=false;
        previousProgress="";
        state="Running";
        color=0xff74edc6;
        append("$ apk "+String.join(" ",args));
        render();
    }

    // Batch bursts from apk so a large transaction cannot flood the UI queue.
    synchronized void append(String line){
        if(closed)return;
        java.util.regex.Matcher progress=PROGRESS.matcher(line);
        if(progress.matches()){
            double total=Double.parseDouble(progress.group(2));
            if(total>0){
                int percent=(int)Math.min(100,100*Double.parseDouble(progress.group(1))/total);
                line=progress.group(3)+"  "+percent+"%";
                if(line.equals(previousProgress))return;
                previousProgress=line;
            }
        }else previousProgress="";
        last=line.length()>LIMIT?line.substring(line.length()-LIMIT):line;
        buffer.append(last).append('\n');
        if(buffer.length()>LIMIT){
            clipped=true;
            int start=buffer.length()-LIMIT;
            int end=buffer.indexOf("\n",start);
            buffer.delete(0,end>=0&&end<buffer.length()-1?end+1:start);
        }
        if(!scheduled){scheduled=true;main.postDelayed(redraw,80);}
    }

    synchronized void end(int code){
        state=code==0?"Complete":"Failed";
        color=code==0?BLUE:0xffff999d;
        append(code<0?"[Could not finish]":"[Exit "+code+"]");
        render();
    }

    private synchronized void render(){
        main.removeCallbacks(redraw);
        scheduled=false;
        if(closed)return;
        latest.setText(last);
        icon.setColorFilter(color);
        if(dialog==null)return;
        badge.setText(state);
        badge.setTextColor(color);
        boolean follow=!scroll.canScrollVertically(1);
        copy.setEnabled(buffer.length()>0);
        copy.setAlpha(copy.isEnabled()?1f:0.45f);
        output.setText(buffer.length()==0?"No output yet. Install a package or refresh the indexes to see the log.":
            (clipped?"[Earlier output trimmed]\n":"")+buffer);
        if(follow){
            ScrollView view=scroll;
            view.post(()->view.scrollTo(0,view.getChildAt(0).getHeight()));
        }
    }

    private int dp(int n){return Math.round(n*owner.getResources().getDisplayMetrics().density);}
    private TextView label(String value,int size,int tint){
        TextView t=new TextView(owner);
        t.setText(value);t.setTextSize(size);t.setTextColor(tint);t.setGravity(Gravity.CENTER);
        return t;
    }
    private void show(){
        if(dialog!=null||closed)return;
        Dialog d=new Dialog(owner);
        dialog=d;
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel=new LinearLayout(owner);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14),dp(10),dp(14),dp(14));
        LinearLayout bar=new LinearLayout(owner);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=label("Package terminal",17,0xffeff7ff);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        ImageButton close=new ImageButton(owner);
        close.setImageResource(R.drawable.ui_clear);
        close.setContentDescription("Close package terminal");
        Controls.button(close,0,12);
        close.setOnClickListener(v->d.dismiss());
        bar.addView(close,dp(48),dp(48));
        panel.addView(bar,-1,dp(52));
        scroll=new ScrollView(owner);
        scroll.setBackground(Controls.surface(scroll,0xff060f19,12));
        output=label("",13,0xffd1eaff);
        output.setGravity(Gravity.TOP|Gravity.START);
        output.setTypeface(Typeface.MONOSPACE);
        output.setTextIsSelectable(true);
        output.setPadding(dp(12),dp(14),dp(12),dp(14));
        scroll.addView(output,-1,-2);
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout footer=new LinearLayout(owner);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(0,dp(10),0,0);
        badge=label("",14,BLUE);
        badge.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        badge.setPadding(dp(6),0,0,0);
        footer.addView(badge,new LinearLayout.LayoutParams(0,-1,1));
        copy=label("Copy log",14,BLUE);
        Controls.button(copy,0xff1c405b,12);
        copy.setOnClickListener(v->{
            owner.getSystemService(ClipboardManager.class).setPrimaryClip(
                ClipData.newPlainText("Alpine package terminal",output.getText().toString()));
            Toast.makeText(owner,"Log copied",Toast.LENGTH_SHORT).show();
        });
        footer.addView(copy,dp(96),dp(46));
        panel.addView(footer,-1,dp(56));
        d.setContentView(panel);
        d.setOnDismissListener(ignored->{
            if(dialog==d){dialog=null;scroll=null;output=null;badge=null;copy=null;}
        });
        Window window=d.getWindow();
        window.setBackgroundDrawable(Controls.surface(panel,PANEL,20));
        d.show();
        View root=owner.getWindow().getDecorView();
        window.setLayout(Math.min(dp(720),root.getWidth()-dp(24)),Math.min(dp(590),root.getHeight()*4/5));
        render();
    }

    synchronized void close(){
        closed=true;
        main.removeCallbacks(redraw);
        if(dialog!=null)dialog.dismiss();
    }
}
