package dev.aiwolfie.alpineterm;

import android.app.*;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BiConsumer;

final class ChatFolderPicker extends Dialog {
    private static final String[] ROOTS={"/root","/mnt/android-projects",OutputFolder.GUEST};
    private static final String[] LABELS={"Alpine home","Android projects","Output"};
    private static final int[] ICONS={R.drawable.peaks,R.drawable.pref_drive,R.drawable.chat_folder};
    private final Activity host;
    private final ChatTheme.Colors colors;
    private final File home;
    private final String current;
    private final boolean folders;
    private final BiConsumer<String,String> select;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ImageButton up;
    private final TextView path,empty,confirm;
    private final ListView list;
    private final ArrayDeque<Entry> stack=new ArrayDeque<>();
    private final ArrayList<Entry> rows=new ArrayList<>();
    private int version;

    private static final class Entry {
        final File file;
        final String name,path;
        final boolean folder;
        final int icon;
        Entry(File file,String name,String path,boolean folder,int icon){
            this.file=file;this.name=name;this.path=path;this.folder=folder;this.icon=icon;
        }
    }

    private int dp(int n){return AlpineUi.dp(host,n);}
    private ImageButton button(int icon,String description){
        ImageButton b=new ImageButton(host);
        b.setImageResource(icon);
        b.setColorFilter(colors.muted);
        b.setContentDescription(description);
        b.setBackground(AlpineUi.ripple(host,AlpineUi.shape(host,0,0,22),22));
        return b;
    }

    ChatFolderPicker(Activity host,ChatTheme.Colors colors,File home,String current,
                     boolean folders,BiConsumer<String,String> select){
        super(host);
        this.host=host;this.colors=colors;this.home=home;this.current=current;
        this.folders=folders;this.select=select;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout body=new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setBackground(AlpineUi.shape(host,colors.sheet,colors.rowBorder,22));
        body.setPadding(dp(12),dp(6),dp(12),dp(12));
        LinearLayout header=new LinearLayout(host);
        header.setGravity(Gravity.CENTER_VERTICAL);
        up=button(R.drawable.ui_back,"Up one folder");
        up.setOnClickListener(v->onBackPressed());
        up.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        header.addView(up,dp(48),dp(48));
        TextView title=AlpineUi.label(host,folders?"New chat folder":"Attach a file",17,colors.ink);
        title.setAccessibilityHeading(true);
        title.setPadding(dp(6),0,0,0);
        PhoneUi.bold(title);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton close=button(R.drawable.close,"Close picker");
        close.setOnClickListener(v->dismiss());
        header.addView(close,dp(48),dp(48));
        body.addView(header,-1,-2);
        path=AlpineUi.label(host,"",12,colors.muted);
        path.setTypeface(host.getResources().getFont(R.font.terminal_mono));
        path.setSingleLine();
        path.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        path.setPadding(dp(7),0,dp(7),dp(12));
        body.addView(path,-1,-2);
        list=new ListView(host);
        list.setDivider(null);
        list.setDividerHeight(dp(6));
        list.setSelector(android.R.color.transparent);
        list.setAdapter(new BaseAdapter(){
            public int getCount(){return rows.size();}
            public Entry getItem(int i){return rows.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                Row row=old==null?new Row():(Row)old;
                row.bind(getItem(i));
                return row;
            }
        });
        list.setOnItemClickListener((p,v,i,id)->{
            Entry entry=rows.get(i);
            if(entry.folder){stack.push(entry);refresh();}
            else choose(entry);
        });
        body.addView(list,new LinearLayout.LayoutParams(-1,-2,1));
        empty=AlpineUi.label(host,"",13,colors.muted);
        empty.setGravity(Gravity.CENTER);
        empty.setMinHeight(dp(64));
        empty.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(empty,-1,-2);
        confirm=AlpineUi.label(host,"Use folder",14,colors.onAccent);
        PhoneUi.bold(confirm);
        confirm.setGravity(Gravity.CENTER);
        confirm.setFocusable(true);
        confirm.setMinHeight(dp(48));
        confirm.setBackground(AlpineUi.ripple(host,AlpineUi.shape(host,colors.accent,0,14),14));
        confirm.setOnClickListener(v->{if(!stack.isEmpty())choose(stack.peek());});
        LinearLayout.LayoutParams footer=new LinearLayout.LayoutParams(-1,-2);
        footer.topMargin=dp(10);
        body.addView(confirm,footer);
        setContentView(body);
        getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        getWindow().setDimAmount(.48f);
        setOnDismissListener(d->{version++;worker.shutdownNow();});
    }

    @Override public void show(){super.show();resize();refresh();}
    void resize(){
        android.content.res.Configuration config=host.getResources().getConfiguration();
        boolean phone=config.screenWidthDp<600;
        getWindow().setGravity(phone?Gravity.BOTTOM:Gravity.CENTER);
        getWindow().setLayout(dp(Math.max(1,Math.min(420,config.screenWidthDp-24))),-2);
    }

    @Override public void onBackPressed(){
        if(stack.isEmpty()){dismiss();return;}
        stack.pop();
        refresh();
    }

    private void choose(Entry entry){
        if(entry.file==null || Files.isSymbolicLink(entry.file.toPath()) ||
                !(entry.folder?entry.file.isDirectory():entry.file.isFile())){
            Toast.makeText(host,"Location no longer available",Toast.LENGTH_SHORT).show();
            refresh();return;
        }
        dismiss();
        select.accept(entry.path,entry.name);
    }

    private void display(List<Entry> entries,String message,boolean allow){
        rows.clear();
        rows.addAll(entries);
        ((BaseAdapter)list.getAdapter()).notifyDataSetChanged();
        list.setVisibility(entries.isEmpty()?View.GONE:View.VISIBLE);
        list.setSelection(0);
        empty.setText(message);
        empty.setVisibility(entries.isEmpty()?View.VISIBLE:View.GONE);
        confirm.setVisibility(folders && allow?View.VISIBLE:View.GONE);
    }

    private void refresh(){
        int stamp=++version;
        Entry parent=stack.peek();
        up.setVisibility(parent==null?View.GONE:View.VISIBLE);
        String location=parent==null?"Current · "+current:parent.path;
        path.setText(location);
        path.setTooltipText(location);
        if(parent==null){
            List<Entry> roots=new ArrayList<>();
            for(int i=0;i<ROOTS.length;i++)
                roots.add(new Entry(null,LABELS[i],ROOTS[i],true,ICONS[i]));
            display(roots,"",false);
            return;
        }
        display(Collections.emptyList(),"Opening folder…",false);
        worker.execute(()->{
            try{
                File base=parent.file;
                if(base==null)base=parent.path.equals(ROOTS[0])?home:
                        parent.path.equals(ROOTS[1])?ProjectStorage.projects(host):ProjectStorage.output(host);
                if(base==null || Files.isSymbolicLink(base.toPath()))throw new SecurityException();
                File[] children=base.listFiles();
                if(children==null)throw new SecurityException();
                List<Entry> entries=new ArrayList<>();
                for(File child:children){
                    if(Thread.currentThread().isInterrupted())return;
                    if(Files.isSymbolicLink(child.toPath()))continue;
                    boolean directory=child.isDirectory();
                    if(!directory && (folders || !child.isFile()))continue;
                    entries.add(new Entry(child,child.getName(),parent.path+"/"+child.getName(),
                            directory,directory?R.drawable.chat_folder:R.drawable.chat_doc));
                }
                entries.sort(Comparator.comparing((Entry e)->!e.folder)
                        .thenComparing(e->e.name,String.CASE_INSENSITIVE_ORDER));
                Entry resolved=new Entry(base,parent.name,parent.path,true,parent.icon);
                host.runOnUiThread(()->{
                    if(!isShowing() || stamp!=version)return;
                    stack.pop();stack.push(resolved);
                    display(entries,folders?"No subfolders here":"This folder is empty",true);
                });
            }catch(SecurityException denied){
                host.runOnUiThread(()->{
                    if(isShowing() && stamp==version)
                        display(Collections.emptyList(),"Folder unavailable. Go back to choose another.",false);
                });
            }
        });
    }

    private final class Row extends LinearLayout {
        final ImageView icon=new ImageView(host),arrow=new ImageView(host);
        final TextView name=AlpineUi.label(host,"",14,colors.ink);
        final TextView detail=AlpineUi.label(host,"",12,colors.muted);
        Row(){
            super(ChatFolderPicker.this.host);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(54));
            setPadding(dp(12),dp(10),dp(12),dp(10));
            icon.setPadding(dp(6),dp(6),dp(6),dp(6));
            icon.setBackground(AlpineUi.shape(host,ChatTheme.mix(colors.row,colors.accent,.12f),0,10));
            addView(icon,dp(34),dp(34));
            LinearLayout labels=new LinearLayout(host);
            labels.setOrientation(VERTICAL);
            labels.setPadding(dp(12),0,dp(6),0);
            PhoneUi.bold(name);
            name.setSingleLine();name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            detail.setSingleLine();detail.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            detail.setPadding(0,dp(3),0,0);
            labels.addView(name,-1,-2);
            labels.addView(detail,-1,-2);
            addView(labels,new LayoutParams(0,-2,1));
            arrow.setImageResource(R.drawable.ui_chevron);
            arrow.setColorFilter(colors.muted);
            addView(arrow,dp(18),dp(18));
        }
        void bind(Entry entry){
            boolean active=current.equals(entry.path);
            boolean root=stack.isEmpty();
            boolean branch=active || current.startsWith(entry.path+"/");
            icon.setImageResource(entry.icon);
            if(entry.icon==R.drawable.peaks)icon.clearColorFilter();else icon.setColorFilter(colors.accent);
            name.setText(entry.name);
            name.setTextColor(branch?colors.accent:colors.ink);
            detail.setText(root?entry.path:active?"Current folder":"");
            detail.setVisibility(root || active?VISIBLE:GONE);
            arrow.setVisibility(entry.folder?VISIBLE:GONE);
            setBackground(AlpineUi.ripple(host,AlpineUi.shape(host,branch?colors.selectedRow:colors.row,
                    branch?colors.accent:colors.rowBorder,14),14));
        }
    }
}
