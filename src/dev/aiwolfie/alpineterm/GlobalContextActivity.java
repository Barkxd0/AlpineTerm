package dev.aiwolfie.alpineterm;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import static dev.aiwolfie.alpineterm.AlpineUi.*;

public final class GlobalContextActivity extends Activity {
    private static final int IMPORT=51;
    private List<GlobalRules> files;
    private SharedPreferences prefs;
    private LinearLayout list;
    private TextView summary,importer;
    static void open(Activity a){a.startActivity(new Intent(a,GlobalContextActivity.class));}
    private int px(int n){return dp(this,n);}
    private void notice(String message){Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
    private LinearLayout row(){
        LinearLayout r=new LinearLayout(this);
        r.setBaselineAligned(false);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }
    private void action(LinearLayout parent,String name,int color,Runnable click){
        TextView b=secondaryButton(this,name,color);
        b.setMinHeight(px(48));
        b.setOnClickListener(v->click.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
        if(parent.getChildCount()==0)parent.setPadding(0,px(8),0,0);
        else lp.setMarginStart(px(8));
        parent.addView(b,lp);
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        prefs=getSharedPreferences(GlobalRules.STORE,0);
        files=GlobalRules.read(prefs.getAll());
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        setContentView(root);
        LinearLayout header=row();
        header.setPadding(px(6),px(4),px(14),px(4));
        header.setBackgroundColor(SURFACE);
        Controls.addBack(this,header);
        TextView title=label(this,"Global Context",PhoneUi.phone(this)?17:19,INK);
        title.setAccessibilityHeading(true);
        title.setPadding(px(6),0,0,0);
        PhoneUi.bold(title);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        root.addView(header,-1,-2);
        root.addView(hairline(this,0));
        ScrollView scroll=new ScrollView(this);
        list=AlpineUi.readingColumn(this,680,14);
        list.setPadding(px(14),px(12),px(14),px(24));
        scroll.addView(list,-1,-2);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout actions=AlpineUi.card(this);
        list.addView(actions,-1,-2);
        TextView help=label(this,"Enabled instructions apply to all models and projects, including queued tasks. Leave out passwords and API keys.",13,MUTED);
        help.setPadding(px(4),px(8),px(4),px(14));
        actions.addView(help,-1,-2);
        importer=primaryButton(this,"Import AGENTS.md files");
        importer.setMinHeight(px(48));
        importer.setOnClickListener(v->{
            Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
            try{startActivityForResult(pick,IMPORT);}
            catch(ActivityNotFoundException e){notice("No file picker available. Use Write instead.");}
        });
        actions.addView(importer,-1,-2);
        LinearLayout controls=row();
        action(controls,"Write",ICE,()->edit(-1));
        action(controls,"Preview",TEAL,()->{
            String rules=GlobalRules.compose(files);
            new AlertDialog.Builder(this).setTitle("Enabled instructions")
                .setMessage(rules.isEmpty()?"No files enabled.":rules)
                .setPositiveButton("Close",null).show();
        });
        actions.addView(controls,-1,-2);
        summary=label(this,"",12,MUTED);
        summary.setPadding(px(4),px(18),0,px(4));
        list.addView(summary);
        render();
    }
    private void updateSummary(){
        int count=0,chars=0;
        for(GlobalRules f:files)if(f.enabled){count++;chars+=f.text.length();}
        summary.setText(files.isEmpty()?"No instructions yet. Imported files stay off until you enable them.":
                String.format(Locale.getDefault(),"%d of %d enabled  ·  %,d characters per prompt",count,files.size(),chars));
    }
    private void render(){
        updateSummary();
        int first=list.indexOfChild(summary)+1;
        list.removeViews(first,list.getChildCount()-first);
        if(files.isEmpty())return;
        for(int i=0;i<files.size();i++){
            final int index=i;
            GlobalRules f=files.get(i);
            LinearLayout card=AlpineUi.card(this),head=row();
            TextView name=label(this,f.name,15,INK);
            PhoneUi.bold(name);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            head.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            Switch toggle=new Switch(this);
            styleSwitch(toggle);
            toggle.setChecked(f.enabled);
            toggle.setContentDescription("Enable "+f.name);
            toggle.setOnCheckedChangeListener((button,checked)->{
                files.set(index,new GlobalRules(f.name,f.text,checked));
                save();
                updateSummary();
            });
            head.setOnClickListener(v->toggle.performClick());
            head.setBackground(AlpineUi.ripple(this,shape(this,CARD,0,10),10));
            head.addView(toggle,-2,px(48));
            card.addView(head);
            TextView excerpt=label(this,f.text.trim(),12,MUTED);
            excerpt.setMaxLines(3);
            excerpt.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(excerpt);
            LinearLayout actions=row();
            action(actions,"Edit",ICE,()->edit(index));
            action(actions,"Remove",ERR,()->new AlertDialog.Builder(this)
                .setTitle("Remove "+f.name+"?").setMessage("The original file will stay on your device.")
                .setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->{
                    files.remove(index); save(); render();
                }).show());
            card.addView(actions,-1,-2);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            lp.topMargin=px(10);
            list.addView(card,lp);
        }
        TextView note=label(this,"Imports are local copies and start disabled. Changes apply to future prompts. Earlier messages may still contain previous instructions. Up to 16 files and 32,000 characters total.",12,MUTED);
        note.setPadding(px(4),px(16),px(4),0);
        list.addView(note);
    }
    private void save(){
        SharedPreferences.Editor e=prefs.edit().clear();
        for(int i=0;i<files.size();i++){
            GlobalRules f=files.get(i);
            e.putString("name"+i,f.name).putString("text"+i,f.text).putBoolean("on"+i,f.enabled);
        }
        e.apply();
    }
    private int total(){
        int sum=0;
        for(GlobalRules f:files)sum+=f.text.length();
        return sum;
    }
    private void edit(int index){
        if(index<0 && files.size()>=GlobalRules.MAX_FILES){notice("Remove a file to add another.");return;}
        GlobalRules old=index<0?new GlobalRules("AGENTS.md","",true):files.get(index);
        LinearLayout form=AlpineUi.card(this);
        EditText name=new EditText(this),text=new EditText(this);
        name.setSingleLine();
        name.setText(old.name);
        name.setHint("Name");
        text.setHint("Write instructions in Markdown");
        text.setMinLines(4);
        text.setMaxLines(10);
        text.setGravity(Gravity.TOP|Gravity.START);
        text.setText(old.text);
        for(EditText field:new EditText[]{name,text}){
            PhoneUi.size(field,14);
            field.setTextColor(INK);
            field.setHintTextColor(MUTED);
            form.addView(field,-1,-2);
        }
        int capacity=GlobalRules.MAX_CHARS-total()+old.text.length();
        TextView counter=label(this,"",12,MUTED);
        counter.setGravity(Gravity.END);
        form.addView(counter,-1,-2);
        Runnable refresh=()->{
            int left=capacity-text.length();
            counter.setTextColor(left<0?ERR:MUTED);
            counter.setText(String.format(Locale.getDefault(),left<0?"%,d characters over the limit":"%,d characters left",Math.abs(left)));
        };
        text.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s){refresh.run();}
        });
        refresh.run();
        ScrollView viewport=new ScrollView(this);
        viewport.addView(form,-1,-2);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(index<0?"New instructions":"Edit instructions")
            .setView(viewport).setNegativeButton("Cancel",null)
            .setPositiveButton(index<0?"Save & enable":"Save",null).create();
        dialog.show();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.getWindow().setLayout(Math.min(px(600),getResources().getDisplayMetrics().widthPixels-px(16)),-2);
        dialog.getButton(-1).setOnClickListener(v->{
            String title=name.getText().toString().trim(),body=text.getText().toString();
            if(title.isEmpty()||title.length()>100){name.setError("Use 1–100 characters");return;}
            if(body.trim().isEmpty()){text.setError("Enter instructions");return;}
            if(total()-old.text.length()+body.length()>GlobalRules.MAX_CHARS){text.setError("Over 32,000 characters total");return;}
            for(GlobalRules file:files){
                if(file!=old && file.text.equals(body)){
                    text.setError("Already saved in "+file.name);
                    return;
                }
            }
            GlobalRules next=new GlobalRules(title,body,old.enabled);
            if(index<0)files.add(next);else files.set(index,next);
            save();render();dialog.dismiss();
        });
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=IMPORT||result!=RESULT_OK||data==null)return;
        Set<Uri> selected=new LinkedHashSet<>();
        if(data.getData()!=null)selected.add(data.getData());
        ClipData clip=data.getClipData();
        if(clip!=null)for(int i=0;i<clip.getItemCount();i++)selected.add(clip.getItemAt(i).getUri());
        importer.setEnabled(false);
        importer.setText("Reading files…");
        new Thread(()->{
            List<GlobalRules> imported=new ArrayList<>();
            for(Uri uri:selected){
                if(imported.size()>=GlobalRules.MAX_FILES)break;
                if(uri==null||!"content".equals(uri.getScheme()))continue;
                try{
                    String title="AGENTS.md";
                    try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
                        if(c!=null&&c.moveToFirst()&&!c.isNull(0))title=c.getString(0);
                    }
                    if(!title.toLowerCase(Locale.ROOT).endsWith(".md")||title.length()>100)continue;
                    try(InputStream in=getContentResolver().openInputStream(uri)){
                        imported.add(new GlobalRules(title,GlobalRules.decode(in),false));
                    }
                }catch(IOException|RuntimeException invalid){ /* Report skipped files after the batch. */ }
            }
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                importer.setEnabled(true);
                importer.setText("Import AGENTS.md files");
                int added=0;
                for(GlobalRules f:imported){
                    if(files.size()>=GlobalRules.MAX_FILES||total()+f.text.length()>GlobalRules.MAX_CHARS)continue;
                    if(files.stream().anyMatch(old->old.text.equals(f.text)))continue;
                    files.add(f);added++;
                }
                save();render();
                int skipped=selected.size()-added;
                notice("Imported "+added+(skipped==0?". Review and enable your files.":
                    ". Skipped "+skipped+" unreadable, duplicate, non-Markdown or oversized selections."));
            });
        },"import-agents").start();
    }
}
