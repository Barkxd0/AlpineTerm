package dev.aiwolfie.alpineterm;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.Typeface;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

public final class WorkspaceActivity extends Activity {
    private ProjectBrain brain;
    private SharedPreferences prefs;
    private String dir,key,model;
    private ChatTheme.Colors color;
    private LinearLayout list;
    private ScrollView scroll;
    private int tab;
    private final String[] tabs={"Runs","Plan","Memory","Tools","More"};
    private final Handler main=new Handler(Looper.getMainLooper());
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout box(boolean vertical){
        LinearLayout v=new LinearLayout(this);
        v.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    private TextView label(String s,int size,int ink){
        TextView v=new TextView(this);
        v.setText(s);v.setTextColor(ink);v.setTextSize(size);
        v.setTypeface(Typeface.create(size>=16?"sans-serif-medium":"sans-serif",0));
        v.setPadding(dp(8),dp(6),dp(8),dp(6));
        return v;
    }
    private TextView action(LinearLayout parent,String name,Runnable run){
        TextView v=label(name,13,color.accent);
        v.setGravity(Gravity.CENTER);v.setMinHeight(dp(46));
        v.setBackground(AlpineUi.ripple(this,AlpineUi.shape(this,color.row,color.rowBorder,14),14));
        v.setOnClickListener(click->run.run());
        LinearLayout.LayoutParams p=parent.getOrientation()==LinearLayout.VERTICAL?
            new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1);
        p.setMargins(dp(2),dp(3),dp(2),dp(3));parent.addView(v,p);
        return v;
    }
    private LinearLayout card(){
        LinearLayout v=box(true);
        v.setPadding(dp(6),dp(6),dp(6),dp(6));
        v.setBackground(AlpineUi.shape(this,color.panel,color.border,16));
        list.addView(v,-1,-2);
        list.addView(new Space(this),1,dp(10));
        return v;
    }
    private void note(String text){list.addView(label(text,13,color.muted));}
    private EditText field(String hint,String value){
        EditText v=new EditText(this);v.setHint(hint);v.setText(value);v.setTextSize(15);
        v.setMinHeight(dp(48));v.setMaxLines(7);v.setTypeface(Typeface.SANS_SERIF);
        return v;
    }
    private interface Save {void accept(String s);}
    private void edit(String title,String initial,Save save){
        EditText v=field(title,initial);
        v.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(24000)});
        new AlertDialog.Builder(this).setTitle(title).setView(v).setNegativeButton("Cancel",null)
            .setPositiveButton("Save",(d,w)->save.accept(v.getText().toString().trim())).show();
    }
    private void detail(String title,String text){
        TextView v=label(text,14,color.ink);v.setTextIsSelectable(true);
        ScrollView s=new ScrollView(this);s.setBackgroundColor(color.panel);s.addView(v);
        new AlertDialog.Builder(this).setTitle(title).setView(s).setPositiveButton("Close",null).show();
    }
    protected void onCreate(Bundle b){
        super.onCreate(b);
        dir=getIntent().getStringExtra("dir");key=getIntent().getStringExtra("key");model=getIntent().getStringExtra("model");
        brain=ProjectBrain.get(this);prefs=brain.prefs();
        SharedPreferences chat=getSharedPreferences("chat",0);
        color=new ChatTheme.Colors(ChatTheme.read(chat.getString("scene","FROST")),
            ChatTheme.isLight(chat.getInt("sceneMode",1),(getResources().getConfiguration().uiMode&48)==32));
        tab=b==null?getIntent().getIntExtra("tab",0):b.getInt("tab");
        render();
    }
    protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putInt("tab",tab);}
    private void render(){
        main.removeCallbacksAndMessages(null);
        boolean wide=getResources().getConfiguration().screenWidthDp>=600;
        LinearLayout root=box(!wide);
        root.setGravity(Gravity.TOP);
        root.setBackground(new ChatScene(color,false));
        root.setPadding(dp(10),dp(6),dp(10),0);
        LinearLayout nav=box(true);
        root.addView(nav,wide?dp(182):-1,-2);
        LinearLayout heading=box(false);
        ImageView back=new ImageView(this);back.setImageResource(R.drawable.ui_back);back.setColorFilter(color.ink);
        back.setContentDescription("Back");back.setOnClickListener(v->finish());
        heading.addView(back,dp(42),dp(48));heading.addView(label("Workspace",18,color.ink));
        nav.addView(heading);
        LinearLayout strip=box(wide);
        nav.addView(strip,-1,-2);
        for(int i=0;i<tabs.length;i++){
            int index=i;
            TextView v=action(strip,tabs[i],()->{tab=index;render();});
            v.setPadding(dp(2),0,dp(2),0);
            if(i==tab){v.setTextColor(color.onAccent);v.setBackground(AlpineUi.shape(this,color.accent,0,14));}
        }
        scroll=new ScrollView(this);list=box(true);
        list.setPadding(dp(4),dp(6),dp(4),dp(24));scroll.addView(list);
        root.addView(scroll,wide?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        note(dir);
        switch(tab){case 0:runs();break;case 1:plan();break;case 2:memory();break;case 3:tools();break;default:more();}
    }
    private void enqueue(String prompt,String engine){
        if(prompt.isEmpty())return;
        if(prompt.length()>24000){Toast.makeText(this,"Queue up to 24,000 characters",1).show();return;}
        brain.sql("INSERT INTO jobs(project,prompt,model,state) VALUES(?,?,?,'Draft')",dir,prompt,engine);
        render();
    }
    private void start(String stop){
        startForegroundService(new Intent(this,AgentQueue.class).putExtra("stop",stop));
        render();
    }
    private void runs(){
        note("Hold Send in chat to copy a text draft here. Two parallel runs · Each OpenCode job starts in a new folder under /root/AlpineRuns. Agents share Alpine permissions. Local runs use Ollama on this device.");
        LinearLayout add=box(false);list.addView(add);
        action(add,"New prompt",()->edit("Agent prompt","",s->enqueue(s,model)));
        action(add,"Local model",()->edit("Ollama model on port 11434",prefs.getString("local",""),m->{
            if(m.isEmpty())return;
            prefs.edit().putString("local",m).apply();
            edit("Local prompt","",s->enqueue(s,"ollama:"+m));
        }));
        action(list,"Run all drafts",()->{
            brain.sql("UPDATE jobs SET state='Ready' WHERE project=? AND state='Draft'",dir);start(null);
        });
        Map<String,TextView> updates=new LinkedHashMap<>();
        try(Cursor c=brain.rows("SELECT id,prompt,model,state,substr(report,1,180) FROM jobs WHERE project=? ORDER BY CASE state WHEN 'Running' THEN 0 WHEN 'Ready' THEN 1 WHEN 'Draft' THEN 2 ELSE 3 END,id DESC",dir)){
            while(c.moveToNext()){
                String id=c.getString(0),prompt=c.getString(1),engine=c.getString(2),state=c.getString(3);
                LinearLayout v=card();
                v.addView(label("#"+id+"  ·  "+state+"  ·  "+(engine.isEmpty()?"Default":engine),12,color.accent));
                v.addView(label(ContextDigest.clip(prompt,250),15,color.ink));
                TextView status=label(ContextDigest.clip(c.getString(4),180),12,color.muted);
                status.setTag(state);v.addView(status);
                LinearLayout row=box(false);v.addView(row);
                if(state.equals("Draft")||state.equals("Ready")){
                    if(state.equals("Draft"))action(row,"Edit",()->edit("Queued prompt",prompt,s->{
                        if(!s.isEmpty())brain.sql("UPDATE jobs SET prompt=? WHERE id=? AND state='Draft'",s,id);
                        render();
                    }));
                    if(state.equals("Ready")){
                        updates.put(id,status);
                        action(row,"Pause to edit",()->{
                            brain.sql("UPDATE jobs SET state='Draft' WHERE id=? AND state='Ready'",id);render();
                        });

                    }else action(row,"Run",()->{brain.sql("UPDATE jobs SET state='Ready' WHERE id=? AND state='Draft'",id);start(null);});
                }else{
                    action(row,"Report",()->{
                        try(Cursor report=brain.rows("SELECT report,session FROM jobs WHERE id=?",id)){
                            if(report.moveToFirst())detail("Run "+id,prompt+"\n\n"+report.getString(0)+"\n"+report.getString(1));
                        }
                    });
                    if(state.equals("Running")){updates.put(id,status);action(row,"Stop",()->start(id));}
                    else action(row,"Copy to draft",()->enqueue(prompt,engine));
                }
                if(!state.equals("Running"))action(row,"Remove",()->new AlertDialog.Builder(this).setMessage("Remove saved run "+id+"? Files stay in Alpine.")
                    .setPositiveButton("Remove",(d,w)->{brain.sql("DELETE FROM jobs WHERE id=? AND state!='Running'",id);render();}).setNegativeButton("Cancel",null).show());
            }
        }
        if(!updates.isEmpty())main.postDelayed(new Runnable(){
            public void run(){
                if(isDestroyed()||isFinishing())return;
                for(Map.Entry<String,TextView> e:updates.entrySet()){
                    try(Cursor c=brain.rows("SELECT state,substr(report,1,180) FROM jobs WHERE id=?",e.getKey())){
                        if(!c.moveToFirst()||!c.getString(0).equals(e.getValue().getTag())){
                            int y=scroll.getScrollY();render();scroll.post(()->scroll.scrollTo(0,y));return;
                        }
                        e.getValue().setText(c.getString(0)+" · "+c.getString(1));
                    }
                }
                main.postDelayed(this,1500);
            }
        },1000);
    }
    protected void onStop(){main.removeCallbacksAndMessages(null);super.onStop();}
    protected void onRestart(){super.onRestart();if(tab==0)render();}
    private void plan(){
        TextView total=label("",16,color.ink);list.addView(total);
        ProgressBar progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);list.addView(progress,-1,dp(12));
        action(list,"Add task",()->edit("Task","",s->{if(!s.isEmpty())brain.sql("INSERT INTO tasks(project,title) VALUES(?,?)",dir,s);render();}));
        int done=0,count=0;
        try(Cursor c=brain.rows("SELECT id,title,done FROM tasks WHERE project=? ORDER BY id",dir)){
            while(c.moveToNext()){
                String id=c.getString(0),title=c.getString(1);
                boolean checked=c.getInt(2)!=0;count++;if(checked)done++;
                CheckBox v=new CheckBox(this);v.setText(title);v.setTextSize(15);v.setTextColor(color.ink);
                v.setMinimumHeight(dp(48));v.setChecked(checked);list.addView(v);
                v.setOnCheckedChangeListener((b,on)->{brain.sql("UPDATE tasks SET done=? WHERE id=?",on?1:0,id);render();});
                v.setOnLongClickListener(view->{new AlertDialog.Builder(this).setItems(new String[]{"Queue as prompt","Remove"},(d,w)->{
                    if(w==0){tab=0;enqueue(title,model);}else{brain.sql("DELETE FROM tasks WHERE id=?",id);render();}
                }).show();return true;});
            }
        }
        total.setText(done+" of "+count+" complete");progress.setMax(Math.max(1,count));progress.setProgress(done);
        note("Hold a task to queue it or remove it.");
    }
    private void memory(){
        action(list,"Project instructions",()->edit("Sent with each project prompt",prefs.getString("instructions:"+dir,""),s->prefs.edit().putString("instructions:"+dir,ContextDigest.clip(s,2000)).apply()));
        CheckBox cb=new CheckBox(this);cb.setText("Include matching file paths and facts in prompts");cb.setTextColor(color.ink);
        cb.setChecked(prefs.getBoolean("retrieve:"+dir,false));list.addView(cb);
        cb.setOnCheckedChangeListener((b,on)->prefs.edit().putBoolean("retrieve:"+dir,on).apply());
        action(list,"Search offline index",()->edit("File or symbol · blank lists files","",s->new Thread(()->{
            String out;try{out=brain.index(dir,s);}catch(Exception e){out=e.getMessage();}
            String result=out;runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())detail("Project index",result);});
        }).start()));
        note("Memory graph · Tap a fact to remove its link.");
        action(list,"Link two facts",()->{
            LinearLayout v=box(true);EditText a=field("Subject",""),b=field("Relation",""),o=field("Object","");
            v.addView(a);v.addView(b);v.addView(o);
            new AlertDialog.Builder(this).setView(v).setPositiveButton("Link",(d,w)->{
                String x=a.getText().toString().trim(),y=b.getText().toString().trim(),z=o.getText().toString().trim();
                if(!x.isEmpty()&&!y.isEmpty()&&!z.isEmpty())brain.sql("INSERT OR IGNORE INTO edges VALUES(?,?,?,?)",dir,x,y,z);
                render();
            }).setNegativeButton("Cancel",null).show();
        });
        try(Cursor c=brain.rows("SELECT rowid,subject,relation,object FROM edges WHERE project=? ORDER BY rowid DESC",dir)){
            while(c.moveToNext()){
                String id=c.getString(0),fact=c.getString(1)+"  →  "+c.getString(2)+"  →  "+c.getString(3);
                action(list,fact,()->new AlertDialog.Builder(this).setMessage(fact).setPositiveButton("Remove link",(d,w)->{
                    brain.sql("DELETE FROM edges WHERE rowid=?",id);render();
                }).setNegativeButton("Cancel",null).show());
            }
        }
    }
    private void tools(){
        EditText q=field("Search commands, paths or output","");q.setTextColor(color.ink);q.setHintTextColor(color.muted);list.addView(q);
        LinearLayout results=box(true);
        action(list,"Search this chat",()->{
            results.removeAllViews();
            Object request=new Object();results.setTag(request);
            String term=q.getText().toString().toLowerCase(Locale.ROOT);
            new Thread(()->{
                List<String[]> matches=new ArrayList<>();
                try{
                    JSONArray rows=new JSONArray(getSharedPreferences("chat",0).getString(key+"messages","[]"));
                    for(int i=rows.length()-1;i>=0&&matches.size()<100;i--){
                        JSONArray r=rows.optJSONArray(i);
                        if(r==null||!"tool_card".equals(r.optString(0))||!r.optString(1).toLowerCase(Locale.ROOT).contains(term))continue;
                        JSONObject t=new JSONObject(r.optString(1));
                        matches.add(new String[]{t.optString("name")+" · "+ContextDigest.clip(t.optString("input"),80),t.toString(2)});
                    }
                }catch(Exception e){matches.add(new String[]{"History unavailable",e.toString()});}
                runOnUiThread(()->{
                    if(!results.isAttachedToWindow()||results.getTag()!=request)return;
                    results.removeAllViews();
                    results.addView(label(matches.size()+" results · latest 100",13,color.muted));
                    for(String[] m:matches)action(results,m[0],()->detail("Tool record",m[1]));
                });
            }).start();
        });
        list.addView(results);
    }
    private void more(){
        action(list,"MCP catalog & custom repositories",()->McpServersActivity.open(this));
        action(list,"Floating shell",()->CodeWindow.show(this,dir,"",""));
        String session=getSharedPreferences("chat",0).getString(key+"session","");
        if(!session.isEmpty())action(list,"Compress session context",()->{
            new AlertDialog.Builder(this).setTitle("Summarize with OpenCode?")
                .setMessage("This queues a model summary of the current history and may consume tokens.")
                .setNegativeButton("Cancel",null).setPositiveButton("Queue summary",(d,w)->new Thread(()->{
                    String message;
                    try{OpenCodeBridge.get(this).compact(session);message="Summary queued";}
                    catch(Exception e){message="Summary unavailable · "+e.getMessage();}
                    String result=message;
                    runOnUiThread(()->Toast.makeText(getApplicationContext(),result,1).show());
                }).start()).show();
        });
        action(list,"Condense chat into a new draft",()->{
            setResult(RESULT_OK,new Intent().putExtra("digest",true));finish();
        });
        note("Keeps the original chat. Review excerpts before sending.");
        String[] names={"Workspace","Plan","Memory","Tool history","Floating shell","MCP catalog"};
        action(list,"Drawer shortcut · "+names[prefs.getInt("shortcut",0)],()->new AlertDialog.Builder(this).setItems(names,(d,w)->{
            prefs.edit().putInt("shortcut",w).apply();render();
        }).show());
        CheckBox cb=new CheckBox(this);cb.setText("Animate theme · pauses in battery saver");cb.setTextColor(color.ink);
        cb.setChecked(prefs.getBoolean("motion",false));list.addView(cb);
        cb.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("motion",on).apply());
    }
}
