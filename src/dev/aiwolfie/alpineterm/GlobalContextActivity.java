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
        b.setMinHeight(px(44));
        b.setOnClickListener(v->click.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
        lp.setMargins(px(2),px(8),px(2),0);
        parent.addView(b,lp);
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        prefs=getSharedPreferences(GlobalRules.STORE,0);
        files=GlobalRules.read(prefs.getAll());
        ScrollView scroll=new ScrollView(this);
        scroll.setBackgroundColor(BG);
        list=new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(px(14),px(10),px(14),px(24));
        scroll.addView(list,-1,-2);
        setContentView(scroll);
        LinearLayout header=row();
        TextView back=label(this,"←",23,ICE);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("Back");
        back.setOnClickListener(v->finish());
        header.addView(back,px(48),px(48));
        TextView title=label(this,"Global Context",19,INK);
        PhoneUi.bold(title);
        header.addView(title);
        list.addView(header);
        TextView help=label(this,"Enabled files go to every model with each new chat prompt and queued run, across all projects. Review them first and leave out secrets.",13,MUTED);
        help.setPadding(px(4),px(8),px(4),px(14));
        list.addView(help);
        importer=primaryButton(this,"Import AGENTS.md files");
        importer.setMinHeight(px(48));
        importer.setOnClickListener(v->{
            Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
            try{startActivityForResult(pick,IMPORT);}
            catch(ActivityNotFoundException e){notice("No file picker available. Use Write instead.");}
        });
        list.addView(importer,-1,-2);
        LinearLayout controls=row();
        action(controls,"Write",ICE,()->edit(-1));
        action(controls,"Preview",TEAL,()->{
            String rules=GlobalRules.compose(files);
            new AlertDialog.Builder(this).setTitle("Enabled instructions")
                .setMessage(rules.isEmpty()?"No files enabled.":rules)
                .setPositiveButton("Close",null).show();
        });
        list.addView(controls);
        summary=label(this,"",12,MUTED);
        summary.setPadding(px(4),px(18),0,px(4));
        list.addView(summary);
        render();
    }
    private void updateSummary(){
        int count=0,chars=0;
        for(GlobalRules f:files)if(f.enabled){count++;chars+=f.text.length();}
        summary.setText(count+" of "+files.size()+" enabled  ·  "+chars+" characters per prompt");
    }
    private void render(){
        updateSummary();
        int first=list.indexOfChild(summary)+1;
        list.removeViews(first,list.getChildCount()-first);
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
            card.addView(actions);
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
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(index<0?"New instructions":"Edit instructions")
            .setView(form).setNegativeButton("Cancel",null)
            .setPositiveButton(index<0?"Save & enable":"Save",null).create();
        dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{
            String title=name.getText().toString().trim(),body=text.getText().toString();
            if(title.isEmpty()||title.length()>100){name.setError("Use 1–100 characters");return;}
            if(body.trim().isEmpty()){text.setError("Enter instructions");return;}
            if(total()-old.text.length()+body.length()>GlobalRules.MAX_CHARS){text.setError("Over 32,000 characters total");return;}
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
