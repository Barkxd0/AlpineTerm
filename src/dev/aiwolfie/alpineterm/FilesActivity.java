package dev.aiwolfie.alpineterm;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.*;
import android.text.format.Formatter;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.*;

public final class FilesActivity extends Activity {
    static void open(Activity owner){owner.startActivity(new Intent(owner,FilesActivity.class));}
    private static final int BG=AlpineUi.BG,PANEL=AlpineUi.CARD,INK=AlpineUi.INK,
        MUTED=AlpineUi.MUTED,ACCENT=AlpineUi.ICE;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private String dir="",file,original;
    private File fs,home,projects;
    private int tab=0,revision;
    private LinearLayout body;
    private EditText editor;
    private TextView state;
    private boolean busy;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private String size(long n){return Formatter.formatFileSize(this,n);}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private TextView text(String value,int sp,int color){
        TextView t=PhoneUi.regular(new TextView(this));
        t.setText(value);t.setTextColor(color);PhoneUi.size(t,sp);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(14),dp(8),dp(14),dp(8));
        return t;
    }
    private LinearLayout row(){
        LinearLayout box=new LinearLayout(this);box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackgroundColor(PANEL);body.addView(box,-1,dp(54));return box;
    }
    private void stretch(LinearLayout row,View v){row.addView(v,new LinearLayout.LayoutParams(0,-1,1));}
    private TextView action(LinearLayout row,String s,Runnable task){
        TextView t=text(s,15,ACCENT);
        t.setGravity(Gravity.CENTER);t.setMinWidth(dp(48));
        t.setBackgroundResource(android.R.drawable.list_selector_background);
        t.setOnClickListener(v->{if(!busy)task.run();});
        row.addView(t,-2,-1);return t;
    }
    private void title(LinearLayout bar,String label){
        TextView t=text(label,19,INK);PhoneUi.bold(t);
        t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.START);stretch(bar,t);
    }
    private GradientDrawable rounded(int color,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;
    }
    private void button(View v,int color,int radius){
        v.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x306daeff),rounded(color,radius),null));
    }
    private ImageView icon(int id,int size){
        ImageView v=new ImageView(this);v.setImageResource(id);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));return v;
    }
    private void primary(LinearLayout bar,String label,Runnable task){
        TextView t=action(bar,label,task);
        t.setTextColor(ACCENT);PhoneUi.bold(t);
        t.setBackground(AlpineUi.ripple(this,AlpineUi.shape(this,0xff193238,AlpineUi.BORDER_FROST,14),14));
        LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)t.getLayoutParams();
        lp.height=dp(38);lp.rightMargin=dp(14);lp.leftMargin=dp(6);
    }
    private void header(String label){
        closeActions();
        body.removeAllViews();
        LinearLayout bar=row();bar.setBackgroundColor(BG);
        TextView back=action(bar,"",this::onBackPressed);
        Controls.back(back);
        if(editor!=null)bar.addView(icon(FileType.of(label,false).icon,30));
        title(bar,label);
        if(editor!=null){primary(bar,"Save",this::save);return;}
        if(tab!=2)primary(bar,"＋ New",this::createMenu);
        else primary(bar,"Refresh",this::browse);
        LinearLayout tabs=row();tabs.setPadding(dp(4),dp(4),dp(4),dp(4));
        tabs.setBackground(AlpineUi.shape(this,AlpineUi.SURFACE,AlpineUi.BORDER,14));
        LinearLayout.LayoutParams layout=(LinearLayout.LayoutParams)tabs.getLayoutParams();
        layout.setMargins(dp(14),dp(8),dp(14),dp(8));layout.height=dp(50);
        String[] labels={"Home","Projects","Storage"};
        for(int i=0;i<3;i++){
            int index=i;
            TextView t=text(labels[i],14,i==tab?INK:MUTED);
            t.setPadding(0,0,0,0);t.setGravity(Gravity.CENTER);
            Controls.tab(t,i==tab);
            t.setOnClickListener(v->{if(!busy){tab=index;dir="";browse();}});
            stretch(tabs,t);
        }
    }
    private Dialog popup(LinearLayout content){
        Dialog d=new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll=new ScrollView(this);scroll.addView(content);
        d.setContentView(scroll);d.setCanceledOnTouchOutside(true);
        Window window=d.getWindow();
        window.setBackgroundDrawable(rounded(0xff192b32,24));
        window.setDimAmount(.65f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        d.show();
        window.setLayout(Math.min(dp(434),getResources().getDisplayMetrics().widthPixels-dp(32)),-2);
        return d;
    }
    private LinearLayout panel(String title){
        LinearLayout wrap=new LinearLayout(this);wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(14),dp(12),dp(14),dp(16));
        TextView heading=text(title,21,INK);PhoneUi.bold(heading);
        wrap.addView(heading);return wrap;
    }
    private void createMenu(){
        LinearLayout box=panel("Create");
        String[] labels={"Folder","File","Text","Shell script","C++","Python"};
        String[] suffix={"","",".txt",".sh",".cpp",".py"};
        Dialog d=popup(box);
        for(int j=0;j<2;j++){
            LinearLayout strip=new LinearLayout(this);box.addView(strip,-1,dp(112));
            for(int k=0;k<3;k++){
                int i=j*3+k;
                LinearLayout tile=new LinearLayout(this);tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER);button(tile,0xff223c43,16);
                tile.addView(icon(FileType.of(suffix[i],i==0).icon,44));
                TextView name=text(labels[i],14,INK);name.setGravity(Gravity.CENTER);
                name.setPadding(0,dp(7),0,0);tile.addView(name);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);
                lp.setMargins(dp(5),dp(5),dp(5),dp(5));strip.addView(tile,lp);
                tile.setOnClickListener(v->{d.dismiss();name(null,i==0,suffix[i]);});
            }
        }
        TextView cancel=text("Cancel",15,ACCENT);cancel.setGravity(Gravity.CENTER);
        cancel.setOnClickListener(v->d.dismiss());box.addView(cancel,-1,dp(46));
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        body.setBackgroundColor(BG);setContentView(body);
        fs=new File(getFilesDir(),"rootfs");home=new File(fs,"root");projects=ProjectStorage.projects(this);
        browse();
    }
    @Override protected void onDestroy(){revision++;io.shutdownNow();super.onDestroy();}
    private interface Work<T>{ T run() throws Exception; }
    private interface Success<T>{ void accept(T value); }
    private <T> void task(boolean lock,Work<T> work,Success<T> done){
        int ticket=++revision;
        busy=lock;
        io.execute(()->{
            try{
                T value=work.run();
                runOnUiThread(()->{if(ticket==revision&&!isFinishing()){busy=false;done.accept(value);}});
            }catch(Exception e){
                runOnUiThread(()->{
                    if(ticket!=revision||isFinishing())return;
                    busy=false;
                    if(editor!=null)editor.setEnabled(true);
                    String msg=e instanceof FileAlreadyExistsException?"Name already exists":
                        e instanceof DirectoryNotEmptyException?"Folder is not empty":
                        e.getMessage()==null?"Cannot access file":e.getMessage();
                    if(lock||tab==2)toast(msg);else body.addView(text(msg,15,MUTED));
                });
            }
        });
    }
    private File base(){return tab==0?home:projects;}
    private void browse(){
        editor=null;
        header(tab==2?"Storage":(tab==0?"/root":"Projects")+(dir.isEmpty()?"":"/"+dir));
        if(tab==2){storage();return;}
        File base=base();String path=dir;
        task(false,()->new LocalFiles(base).list(path),entries->{
            if(entries.isEmpty()){
                LinearLayout empty=new LinearLayout(this);empty.setOrientation(LinearLayout.VERTICAL);
                empty.setGravity(Gravity.CENTER);empty.addView(icon(R.drawable.ft_folder,58));
                TextView message=text("This folder is empty",18,INK);
                message.setGravity(Gravity.CENTER);
                empty.addView(message);
                TextView create=text("＋ Create a file or folder",15,ACCENT);
                button(create,PANEL,14);
                create.setGravity(Gravity.CENTER);
                create.setOnClickListener(v->{if(!busy)createMenu();});
                empty.addView(create,-2,dp(48));
                body.addView(empty,-1,-1);return;
            }
            list(entries);
        });
    }
    private SwipeRow revealed;
    private void closeActions(){
        if(revealed!=null)revealed.setOpen(false);
    }
    private void confirmDelete(LocalFiles.Entry item){
        LinearLayout box=panel("Delete "+item.name+"?");
        box.addView(text("This cannot be undone."+(item.folder?" The folder must be empty.":""),15,INK));
        LinearLayout actions=new LinearLayout(this);
        actions.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        box.addView(actions,-1,dp(54));
        Dialog dialog=popup(box);
        action(actions,"Cancel",dialog::dismiss);
        TextView delete=action(actions,"Delete",()->{
            dialog.dismiss();
            File base=base();String path=dir;
            task(true,()->{new LocalFiles(base).delete(path,item.name);return true;},ok->browse());
        });
        delete.setTextColor(0xffffa7b6);button(delete,0xff512034,14);
        LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)delete.getLayoutParams();
        lp.height=dp(42);lp.rightMargin=dp(10);
    }

    private final class SwipeRow extends FrameLayout {
        final LinearLayout front=new LinearLayout(FilesActivity.this);
        final LinearLayout actions=new LinearLayout(FilesActivity.this);
        final ImageView badge=icon(R.drawable.ft_file,40),chevron=icon(R.drawable.ui_chevron,14);
        final TextView filename=text("",16,INK),type=text("",13,MUTED);
        final int distance=dp(156),slop=ViewConfiguration.get(getContext()).getScaledTouchSlop();
        LocalFiles.Entry item;
        boolean reserved,dragging,wasOpen,vertical;
        float downX,downY,offset;

        SwipeRow(){
            super(FilesActivity.this);
            setMinimumHeight(dp(64));
            actions.setBackground(AlpineUi.shape(FilesActivity.this,AlpineUi.SURFACE,AlpineUi.BORDER,14));
            actions.setTranslationX(distance);
            actions.setVisibility(INVISIBLE);
            addAction("Rename",R.drawable.ic_rename,0xff103e62,0xff89dcff,()->name(item.name,item.folder,""));
            addAction("Delete",R.drawable.ic_delete,0xff481c33,0xffff9da9,()->confirmDelete(item));
            addView(front,new FrameLayout.LayoutParams(-1,-1));
            addView(actions,new FrameLayout.LayoutParams(distance,-1,Gravity.RIGHT));
            front.setGravity(Gravity.CENTER_VERTICAL);
            front.setPadding(dp(14),dp(10),dp(12),dp(10));
            front.setBackground(AlpineUi.ripple(FilesActivity.this,
                    AlpineUi.shape(FilesActivity.this,PANEL,AlpineUi.BORDER,14),14));
            front.addView(badge);
            LinearLayout info=new LinearLayout(FilesActivity.this);
            info.setOrientation(LinearLayout.VERTICAL);
            filename.setSingleLine();filename.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            filename.setPadding(dp(14),0,0,0);if(!PhoneUi.phone(FilesActivity.this)) filename.setTypeface(Typeface.create("sans-serif-medium",0));
            type.setPadding(dp(14),dp(3),0,0);
            info.addView(filename);info.addView(type);
            front.addView(info,new LinearLayout.LayoutParams(0,-2,1));
            chevron.setColorFilter(MUTED);
            LinearLayout.LayoutParams clp=(LinearLayout.LayoutParams)chevron.getLayoutParams();
            clp.leftMargin=dp(8);clp.rightMargin=dp(4);
            front.addView(chevron);
            front.setOnClickListener(v->{
                if(busy)return;
                if(revealed!=null){closeActions();return;}
                String next=dir.isEmpty()?item.name:dir+"/"+item.name;
                if(item.folder){dir=next;browse();}else edit(next);
            });
            front.setOnLongClickListener(v->{
                if(!busy&&!reserved)setOpen(revealed!=this);
                return true;
            });
        }
        private void addAction(String label,int drawable,int color,int tint,Runnable task){
            TextView control=text(label,12,tint);
            control.setGravity(Gravity.CENTER);control.setPadding(0,dp(10),0,dp(10));
            control.setCompoundDrawablesWithIntrinsicBounds(0,drawable,0,0);
            control.setCompoundDrawablePadding(dp(4));
            button(control,color,12);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);
            lp.setMargins(dp(3),dp(5),dp(3),dp(5));actions.addView(control,lp);
            control.setOnClickListener(v->{
                if(busy||reserved||revealed!=this)return;
                closeActions();task.run();
            });
        }
        void bind(LocalFiles.Entry entry){
            if(item!=entry)reset();
            item=entry;
            reserved=tab==0&&dir.isEmpty()&&item.name.equals("storage");
            FileType kind=FileType.of(item.name,item.folder);
            badge.setImageResource(kind.icon);filename.setText(item.name);
            type.setText(item.folder?"Folder":kind.label+"   ·   "+size(item.size));
            chevron.setVisibility(reserved?INVISIBLE:VISIBLE);
        }
        void reset(){
            if(revealed==this)revealed=null;
            actions.animate().cancel();actions.setTranslationX(distance);
            front.setPadding(dp(14),dp(10),dp(12),dp(10));
            actions.setVisibility(INVISIBLE);dragging=false;
        }
        @Override protected void onDetachedFromWindow(){
            reset();super.onDetachedFromWindow();
        }
        void setOpen(boolean open){
            if(open&&revealed!=this)closeActions();
            if(open)revealed=this;
            else if(revealed==this)revealed=null;
            actions.animate().cancel();
            if(open)actions.setVisibility(VISIBLE);
            front.setPadding(dp(14),dp(10),dp(12)+(open?distance:0),dp(10));
            actions.animate().translationX(open?0:distance).setDuration(150).withEndAction(()->{
                if(revealed!=this&&!dragging)actions.setVisibility(INVISIBLE);
            }).start();
        }
        @Override public boolean onInterceptTouchEvent(MotionEvent e){
            if(busy||reserved)return false;
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
                downX=e.getX();downY=e.getY();dragging=vertical=false;
                wasOpen=revealed==this;
                offset=actions.getTranslationX();
            }else if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&!vertical){
                float dx=e.getX()-downX,dy=e.getY()-downY;
                if(Math.abs(dy)>slop&&Math.abs(dy)>=Math.abs(dx)){vertical=true;return false;}
                if(Math.abs(dx)>slop&&Math.abs(dx)>Math.abs(dy)*1.3f&&(dx<0||wasOpen)){
                    if(revealed!=this)closeActions();
                    dragging=true;actions.animate().cancel();actions.setVisibility(VISIBLE);
                    getParent().requestDisallowInterceptTouchEvent(true);
                    slide(dx);return true;
                }
            }
            return false;
        }
        void slide(float dx){
            actions.setTranslationX(Math.max(0,Math.min(distance,offset+dx)));
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(!dragging)return super.onTouchEvent(e);
            int a=e.getActionMasked();
            if(a==MotionEvent.ACTION_MOVE)slide(e.getX()-downX);
            if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL){
                dragging=false;getParent().requestDisallowInterceptTouchEvent(false);
                if(a==MotionEvent.ACTION_UP)slide(e.getX()-downX);
                setOpen(a==MotionEvent.ACTION_CANCEL?wasOpen:
                    actions.getTranslationX()<distance*(wasOpen?.28f:.72f));
            }
            return true;
        }
    }

    private void list(List<LocalFiles.Entry> entries){
        ListView list = AlpineUi.readingList(this, 860, 12);
        list.setDivider(null);list.setDividerHeight(dp(8));
        list.setPadding(dp(12),dp(6),dp(12),dp(16));list.setClipToPadding(false);
        list.setAdapter(new BaseAdapter(){
            public int getCount(){return entries.size();}
            public LocalFiles.Entry getItem(int i){return entries.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                SwipeRow row=old==null?new SwipeRow():(SwipeRow)old;
                row.bind(getItem(i));
                return row;
            }
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener(){
            public void onScroll(AbsListView v,int first,int visible,int count){}
            public void onScrollStateChanged(AbsListView v,int state){
                if(state!=SCROLL_STATE_IDLE)closeActions();
            }
        });
        TextView count=text(entries.size()==1?"1 item":entries.size()+" items",13,MUTED);
        LinearLayout summary=row();
        summary.setBackgroundColor(BG);
        summary.getLayoutParams().height=dp(42);
        count.setTextColor(ACCENT);
        summary.addView(count);
        TextView hint=text("Swipe left for actions",13,MUTED);
        hint.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        stretch(summary,hint);
        body.addView(list,-1,-1);
    }
    private void name(String old,boolean folder,String suffix){
        LinearLayout box=panel(old!=null?"Rename":folder?"New folder":"New file");
        LinearLayout fieldRow=new LinearLayout(this);fieldRow.setGravity(Gravity.CENTER_VERTICAL);
        fieldRow.setBackground(rounded(BG,12));fieldRow.setPadding(dp(12),0,dp(8),0);
        LinearLayout.LayoutParams rowParams=new LinearLayout.LayoutParams(-1,dp(62));
        rowParams.setMargins(dp(6),dp(10),dp(6),dp(14));box.addView(fieldRow,rowParams);
        ImageView preview=icon(FileType.of(old==null?suffix:old,folder).icon,32);fieldRow.addView(preview);
        EditText field=new EditText(this);field.setSingleLine();field.setHint(folder?"Folder name":"File name");
        field.setTextColor(INK);field.setHintTextColor(MUTED);PhoneUi.size(field,16);field.setBackground(null);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        field.setPadding(dp(12),0,0,0);stretch(fieldRow,field);
        if(old!=null){field.setText(old);field.selectAll();}
        // Keep template extensions outside the editable text so IMEs cannot
        // move the cursor past them when the field gains focus.
        TextView ending=text(suffix,16,ACCENT);
        ending.setPadding(dp(4),0,dp(8),0);
        if(!suffix.isEmpty())fieldRow.addView(ending,-2,-1);
        field.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence t,int s,int n,int z){}
            public void onTextChanged(CharSequence t,int s,int n,int z){}
            public void afterTextChanged(Editable value){
                String typed=value.toString();
                ending.setVisibility(typed.endsWith(suffix)?View.GONE:View.VISIBLE);
                preview.setImageResource(FileType.of(typed.endsWith(suffix)?typed:typed+suffix,folder).icon);
            }
        });
        LinearLayout actions=new LinearLayout(this);actions.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        box.addView(actions,-1,dp(48));
        Dialog d=popup(box);
        Runnable submit=()->{
            String typed=field.getText().toString(),path=dir;File base=base();
            String name=typed.endsWith(suffix)?typed:typed+suffix;
            if(typed.trim().isEmpty()||name.equals(suffix)||name.contains("/")||name.equals(".")||name.equals("..")){
                field.setError("Enter a valid name");return;
            }
            if(name.equals(old)){d.dismiss();return;}
            d.dismiss();
            task(true,()->{
                LocalFiles files=new LocalFiles(base);
                if(old==null)files.create(path,name,folder);else files.rename(path,old,name);
                return LocalFiles.join(path,name);
            },next->{if(old==null&&!folder)edit(next);else browse();});
        };
        action(actions,"Cancel",d::dismiss);
        primary(actions,old==null?"Create":"Rename",submit);
        field.setOnEditorActionListener((v,id,key)->{
            if(id!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE)return false;
            if(!busy)submit.run();return true;
        });
        field.requestFocus();
        field.post(()->getSystemService(InputMethodManager.class).showSoftInput(field,0));
    }
    private void edit(String path){
        File base=base();
        task(true,()->new LocalFiles(base).read(path),content->{
            file=path;original=content;editor=new EditText(this);
            header(new File(file).getName());
            LinearLayout tools=row();
            action(tools,"Tab",()->editor.getText().replace(Math.min(editor.getSelectionStart(),editor.getSelectionEnd()),
                    Math.max(editor.getSelectionStart(),editor.getSelectionEnd()),"\t"));
            action(tools,"Undo",()->editor.onTextContextMenuItem(android.R.id.undo));
            action(tools,"Redo",()->editor.onTextContextMenuItem(android.R.id.redo));
            state=text("UTF-8",12,MUTED);stretch(tools,state);
            editor.setGravity(Gravity.TOP|Gravity.START);
            editor.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            editor.setTypeface(Typeface.MONOSPACE);editor.setTextSize(15);
            editor.setBackgroundColor(BG);editor.setTextColor(INK);editor.setHorizontallyScrolling(true);
            editor.setPadding(dp(12),dp(10),dp(12),dp(10));
            editor.setText(content);editor.setSelection(0);
            editor.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence t,int s,int n,int z){}
                public void onTextChanged(CharSequence t,int s,int n,int z){}
                public void afterTextChanged(Editable t){state.setText("Edited");}
            });
            body.addView(editor,-1,-1);
            editor.requestFocus();
        });
    }
    private void save(){
        if(editor==null||busy)return;
        File base=base();String path=file,old=original,now=editor.getText().toString();
        if(now.equals(old)){toast("No changes");return;}
        editor.setEnabled(false);
        task(true,()->{new LocalFiles(base).save(path,old,now);return true;},ok->{
            original=now;editor.setEnabled(true);editor.requestFocus();
            state.setText("Saved");
        });
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(editor!=null&&e.isCtrlPressed()&&e.getKeyCode()==KeyEvent.KEYCODE_S){
            if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0)save();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
    private void leaveEditor(){
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(editor.getWindowToken(),0);browse();
    }
    @Override public void onBackPressed(){
        if(revealed!=null){closeActions();return;}
        if(busy)return;
        if(editor!=null){
            if(original.contentEquals(editor.getText()))leaveEditor();
            else new AlertDialog.Builder(this).setTitle("Discard unsaved edits?")
                .setNegativeButton("Keep editing",null).setPositiveButton("Discard",(d,w)->leaveEditor()).show();
        }else if(!dir.isEmpty()){
            int slash=dir.lastIndexOf('/');dir=slash<0?"":dir.substring(0,slash);browse();
        }else finish();
    }
    private TextView card(LinearLayout stack,String label,String detail){
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(AlpineUi.shape(this,PANEL,AlpineUi.BORDER,14));
        card.setPadding(dp(16),dp(14),dp(16),dp(14));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(12);stack.addView(card,lp);
        TextView heading=text(label,17,ACCENT);PhoneUi.bold(heading);heading.setPadding(0,0,0,dp(4));card.addView(heading);
        TextView info=text(detail,14,INK);info.setLineSpacing(0,1.2f);info.setTextIsSelectable(true);card.addView(info);
        return heading;
    }
    private void storage(){
        ScrollView scroll=new ScrollView(this);
        LinearLayout stack=new LinearLayout(this);stack.setOrientation(LinearLayout.VERTICAL);
        int pad=dp(14);stack.setPadding(pad,pad,pad,pad);scroll.addView(stack);body.addView(scroll,-1,-1);
        TextView linux=card(stack,"Alpine filesystem   ·   Measuring…","Internal app storage\n"+fs+
                "\n\nPackages install here. Updates keep your packages and home files. Uninstalling Alpine Terminal removes both.");
        TextView user=card(stack,"Home","/root   ·   Included in the Alpine total\n"+home);
        TextView shared=card(stack,"Projects",projects==null?"Storage unavailable":projects+
                "\n\nBack up this app folder before uninstalling. Copy important files to Android Downloads or Documents.");
        stack.addView(text("Sizes count readable files and exclude linked folders. Android may report a different size on disk.",13,MUTED));
        card(stack,"Shared files","Files you copy to public Downloads and Documents stay on your device. Deleting an APK installer does not uninstall the app.");
        task(false,()->new long[]{LocalFiles.bytes(fs),LocalFiles.bytes(home),projects==null?0:LocalFiles.bytes(projects)},sizes->{
            linux.setText("Alpine filesystem   ·   "+size(sizes[0]));
            user.setText("Home   ·   "+size(sizes[1]));
            if(projects!=null)shared.setText("Projects   ·   "+size(sizes[2]));
        });
    }
}
