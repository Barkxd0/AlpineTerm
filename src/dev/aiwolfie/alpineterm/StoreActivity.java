package dev.aiwolfie.alpineterm;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

public final class StoreActivity extends Activity {
    static void open(Activity a){a.startActivity(new Intent(a,StoreActivity.class));}
    private static final int BG=AlpineUi.BG,PANEL=AlpineUi.CARD,INK=AlpineUi.INK,BLUE=AlpineUi.ICE,MUTED=AlpineUi.MUTED;
    private static final String[] POPULAR={"git","curl","bash","nano","python3","py3-pip","nodejs","npm","fastfetch","htop","neovim","wget","zip","unzip","jq","ripgrep","build-base","cmake","rust","cargo","sdl2"};
    private static final String[] SUMMARIES={
        "Track changes in your projects","Transfer data over HTTP and more","GNU command shell",
        "Simple terminal text editor","Python interpreter","Install Python packages",
        "JavaScript runtime","Manage Node.js packages","System information at a glance",
        "Interactive process monitor","Keyboard-driven code editor","Download files from the web",
        "Create ZIP archives","Extract ZIP archives","Filter and format JSON",
        "Search text across files","GCC, G++ and Make","Configure native builds",
        "Rust compiler","Rust package manager","Graphics, sound and input library"};
    private static final String[] MARKS={"git","↕",">_","N","Py","pip","JS","npm","FF","▥","NV","↓","Zip","UZ","{}","rg","C+","CM","Rs","Cr","SDL"};
    private static final int[] TINTS={0xff65caff,0xff34d399,0xff38bdf8,0xfffbbf24,0xffa78bfa,0xfff472b6};
    private static final String[] ANDROID={"android-tools-adb","android-tools-fastboot","openjdk17-jdk","openjdk21-jdk","gradle","cmake","build-base","gdb"};
    private static final String[] DETAILS={"Android Debug Bridge","Fastboot command line","Java 17 compiler and runtime","Java 21 compiler and runtime","Build automation","Native build configuration","GCC, G++ and Make","Native debugger"};
    private static final String[] REVERSE={"re-preset-all","radare2","frida-tools","apktool","rea-agents","gdb","binutils","openjdk17-jre-headless","python3","py3-pip","nodejs","npm"};
    private static final String[] REV_DETAILS={
        "Quick setup preset: radare2 + frida-tools + apktool",
        "Reverse engineering framework, disassembler & binary analyzer",
        "Dynamic instrumentation CLI (frida, frida-ps, frida-trace) via pip",
        "Decode & rebuild Android APKs + smali via OpenJDK 17",
        "REA Reverse Engineering CLI & MCP server (adds 'rea' to OpenCode MCP)",
        "GNU debugger",
        "ELF utilities (objdump, readelf, strings, nm)",
        "Java 17 headless runtime (needed for apktool)",
        "Python 3 interpreter",
        "Python package installer",
        "Node.js runtime (needed for REA MCP)",
        "Node package manager"};
    private static final String[] REV_MARKS={"RE+","r2","Fr","AT","RE","gdb","ELF","JVM","Py","pip","JS","npm"};
    private static final Pattern NAME=Pattern.compile("[A-Za-z0-9][A-Za-z0-9+._-]*");
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final TreeMap<String,String> installed=new TreeMap<>();
    private final ArrayList<String> catalog=new ArrayList<>(),shown=new ArrayList<>();
    private final TextView[] tabs=new TextView[4];
    private TextView status,refresh,log;
    private PackageLog terminal;
    private EditText search;
    private ImageButton clear;
    private TextView empty;
    private ProgressBar progress;
    private ListView list;
    private BaseAdapter adapter;
    private VScreenFab vscreenFab;
    private int tab;
    private boolean busy,reading;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable bg(int color){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(12));return g;
    }
    private GradientDrawable boxBg(int color,int stroke,int radius){
        return AlpineUi.shape(this,color,stroke,radius);
    }
    private TextView label(String s,int size,int color){
        TextView t=PhoneUi.regular(new TextView(this));t.setText(s);PhoneUi.size(t,size);t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);t.setPadding(dp(10),0,dp(10),0);return t;
    }
    private LinearLayout row(){
        LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);return r;
    }
    private void flex(LinearLayout row,View v){row.addView(v,new LinearLayout.LayoutParams(0,-1,1));}
    private void note(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        boolean phone=PhoneUi.phone(this);
        android.content.res.Configuration config=getResources().getConfiguration();
        boolean large=phone && config.fontScale>1.25f;
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);root.setPadding(dp(12),dp(6),dp(12),0);setContentView(root);
        LinearLayout bar=row();root.addView(bar,-1,dp(54));
        TextView back=label("",14,BLUE);Controls.back(back);back.setOnClickListener(v->onBackPressed());
        bar.addView(back,dp(48),-1);
        TextView title=label("Package store",19,INK);
        PhoneUi.bold(title);
        title.setSingleLine();
        if(phone) title.setPadding(0,0,dp(4),0);
        title.setAutoSizeTextTypeUniformWithConfiguration(14,phone?17:20,1,
                phone?android.util.TypedValue.COMPLEX_UNIT_DIP:android.util.TypedValue.COMPLEX_UNIT_SP);
        flex(bar,title);
        ImageButton console=new ImageButton(this);
        LinearLayout.LayoutParams consoleSize=new LinearLayout.LayoutParams(dp(48),dp(46));
        consoleSize.rightMargin=dp(phone?4:8);
        bar.addView(console,consoleSize);
        refresh=label("Refresh",14,BLUE);refresh.setOnClickListener(v->{if(!busy)execute("Refresh indexes","update",null);});refresh.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ui_refresh,0,0,0);
        refresh.setCompoundDrawablePadding(dp(6));
        if(phone || config.screenWidthDp<390){
            refresh.setText("");refresh.setContentDescription("Refresh indexes");
            refresh.setTooltipText("Refresh indexes");refresh.setPadding(dp(13),0,dp(13),0);
            refresh.setCompoundDrawablePadding(0);
        }
        refresh.setBackground(AlpineUi.ripple(this,boxBg(PANEL,AlpineUi.BORDER_FROST,14),14));
        bar.addView(refresh,-2,dp(44));
        search=new EditText(this);search.setSingleLine();search.setBackground(null);
        search.setTextColor(INK);PhoneUi.size(search,15);search.setHintTextColor(MUTED);
        search.setPadding(dp(16),0,dp(16),0);search.setHint(phone?"Search packages":"Search all Alpine & RE packages");
        search.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        PhoneUi.regular(search);
        LinearLayout field=row();field.setBackground(boxBg(AlpineUi.FIELD,AlpineUi.BORDER,14));
        search.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ui_search,0,0,0);
        search.setCompoundDrawablePadding(dp(10));
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        flex(field,search);
        clear=new ImageButton(this);clear.setImageResource(R.drawable.ui_clear);
        clear.setContentDescription("Clear search");Controls.button(clear,0,12);
        clear.setOnClickListener(v->search.setText(""));
        field.addView(clear,dp(48),-1);
        LinearLayout.LayoutParams fieldSize=new LinearLayout.LayoutParams(-1,dp(large?60:48));
        fieldSize.setMargins(0,dp(8),0,dp(10));root.addView(field,fieldSize);
        LinearLayout filters=row();
        filters.setPadding(dp(4),dp(4),dp(4),dp(4));
        filters.setBackground(boxBg(AlpineUi.FIELD,AlpineUi.BORDER,14));
        root.addView(filters,-1,dp(phone?52:48));
        for(int i=0;i<4;i++){
            int index=i;
            TextView t=label(new String[]{"Popular","Android","Reverse","Installed"}[i],13,INK);
            t.setSingleLine();
            if(phone) {
                // Reserve a little space between labels, even with large system fonts.
                t.setHorizontallyScrolling(false);
                int preferred=Math.round(t.getTextSize());
                t.setAutoSizeTextTypeUniformWithConfiguration(dp(10),Math.max(dp(10)+1,preferred),
                        1,android.util.TypedValue.COMPLEX_UNIT_PX);
            }
            tabs[i]=t;t.setGravity(Gravity.CENTER);t.setPadding(dp(3),0,dp(3),0);flex(filters,t);
            t.setOnClickListener(v->{tab=index;search.setText("");filter();});
        }
        LinearLayout summary=row();
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleSmall);
        summary.addView(progress,dp(20),dp(20));
        status=label("",phone?12:13,MUTED);
        if(phone) {
            status.setPadding(dp(6),dp(8),dp(6),dp(8));
            status.setMinHeight(dp(40));
            summary.addView(status,new LinearLayout.LayoutParams(0,-2,1));
            root.addView(summary,-1,-2);
        } else { flex(summary,status);root.addView(summary,-1,dp(44)); }
        log=label("",12,BLUE);log.setTypeface(Typeface.MONOSPACE);log.setMaxLines(3);
        log.setVisibility(View.GONE);root.addView(log,-1,dp(64));
        terminal=new PackageLog(this,log,console);
        list=new ListView(this);list.setDivider(null);list.setDividerHeight(dp(8));
        list.setPadding(0,dp(4),0,dp(14));list.setClipToPadding(false);
        adapter=new BaseAdapter(){
            public int getCount(){return shown.size();}
            public String getItem(int i){return shown.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View reuse,ViewGroup parent){
                LinearLayout line=(LinearLayout)reuse;
                if(line==null){
                    line=row();line.setMinimumHeight(dp(74));line.setPadding(dp(14),dp(10),dp(12),dp(10));
                    TextView badge=label("",13,BLUE);badge.setGravity(Gravity.CENTER);badge.setPadding(0,0,0,0);
                    badge.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
                    badge.setBackground(AlpineUi.shape(StoreActivity.this,AlpineUi.SURFACE,AlpineUi.BORDER,10));
                    line.setBackground(AlpineUi.ripple(StoreActivity.this,
                            AlpineUi.shape(StoreActivity.this,PANEL,AlpineUi.BORDER,14),14));
                    if(phone) {
                        line.setPadding(dp(12),dp(12),dp(12),dp(12));
                        PhoneUi.bold(badge);
                        badge.setSingleLine();
                        badge.setAutoSizeTextTypeUniformWithConfiguration(8,12,1,android.util.TypedValue.COMPLEX_UNIT_DIP);
                        if(large) badge.setVisibility(View.GONE);
                    }
                    int badgeSize=dp(phone?36:42);
                    line.addView(badge,badgeSize,badgeSize);
                    LinearLayout info=new LinearLayout(StoreActivity.this);info.setOrientation(LinearLayout.VERTICAL);
                    info.setGravity(Gravity.CENTER_VERTICAL);
                    TextView name=label("",phone?14:16,INK);
                    PhoneUi.bold(name);
                    if(phone) {
                        name.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
                        name.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
                    } else { name.setSingleLine();name.setEllipsize(TextUtils.TruncateAt.MIDDLE); }
                    info.addView(name);TextView detail=label("",12,MUTED);detail.setMaxLines(2);detail.setEllipsize(TextUtils.TruncateAt.END);
                    detail.setPadding(dp(10),dp(3),dp(6),0);info.addView(detail);line.addView(info,new LinearLayout.LayoutParams(0,-2,1));
                    TextView button=label("",phone?12:13,BLUE);
                    button.setGravity(Gravity.CENTER);
                    if(phone) {
                        button.setPadding(dp(4),0,dp(4),0);
                        button.setSingleLine();
                        button.setAutoSizeTextTypeUniformWithConfiguration(10,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                    }
                    line.addView(button,dp(phone?76:96),dp(phone?44:38));
                }
                String pkg=getItem(i);boolean has=installed.containsKey(pkg);
                int k=Arrays.asList(ANDROID).indexOf(pkg);
                int popular=Arrays.asList(POPULAR).indexOf(pkg);
                int rev=Arrays.asList(REVERSE).indexOf(pkg);
                TextView badge=(TextView)line.getChildAt(0);
                int tint=TINTS[popular>=0?popular%TINTS.length:rev>=0?rev%TINTS.length:Math.floorMod(pkg.hashCode(),TINTS.length)];
                badge.setTextColor(tint);
                badge.setBackground(boxBg(Color.rgb(12+Color.red(tint)/7,20+Color.green(tint)/7,30+Color.blue(tint)/7),0,11));
                badge.setText(popular>=0?MARKS[popular]:rev>=0?REV_MARKS[rev]:k==0?"ADB":k==1?"FB":
                        pkg.substring(0,Math.min(2,pkg.length())).toUpperCase(Locale.ROOT));
                LinearLayout info=(LinearLayout)line.getChildAt(1);
                ((TextView)info.getChildAt(0)).setText("re-preset-all".equals(pkg)?"RE Stack Preset":pkg);
                ((TextView)info.getChildAt(1)).setText(has?"Installed · "+installed.get(pkg):
                        rev>=0?REV_DETAILS[rev]:popular>=0?SUMMARIES[popular]:k>=0?DETAILS[k]:"Alpine package");
                TextView btn=(TextView)line.getChildAt(2);
                boolean preset=isPreset(pkg);
                btn.setText(reading?"…":has?(preset?"Reinstall":"Manage"):(preset?"Setup":"Install"));
                btn.setBackground(boxBg(has?0xff102c25:0xff14263b,has?0xff1d5646:AlpineUi.BORDER_FROST,11));
                btn.setTextColor(has?AlpineUi.GREEN:BLUE);
                btn.setCompoundDrawablesWithIntrinsicBounds(phone||has||reading?0:R.drawable.ui_download,0,0,0);
                btn.setAlpha(busy?0.55f:1f);
                return line;
            }
        };
        list.setAdapter(adapter);root.addView(list,-1,0);((LinearLayout.LayoutParams)list.getLayoutParams()).weight=1;
        empty=label("",16,MUTED);empty.setGravity(Gravity.CENTER);
        root.addView(empty,new LinearLayout.LayoutParams(-1,0,1));
        list.setEmptyView(empty);
        list.setOnItemClickListener((p,v,i,id)->{if(!busy)select(shown.get(i));});
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence t,int s,int n,int z){}
            public void onTextChanged(CharSequence t,int s,int n,int z){}
            public void afterTextChanged(Editable t){filter();}
        });
        vscreenFab=VScreenFab.attach(this);
        filter();load();
    }
    @Override protected void onResume(){
        super.onResume();
        if(vscreenFab!=null)vscreenFab.onResume();
    }
    @Override protected void onPause(){
        if(vscreenFab!=null)vscreenFab.onPause();
        super.onPause();
    }
    private static boolean isPreset(String pkg){
        return "re-preset-all".equals(pkg)||"frida-tools".equals(pkg)||"apktool".equals(pkg)||"rea-agents".equals(pkg);
    }
    private void filter(){
        String query=search.getText().toString().trim().toLowerCase(Locale.ROOT);
        for(int i=0;i<4;i++){
            boolean active=query.isEmpty()&&i==tab;
            Controls.tab(tabs[i],active);
            if(PhoneUi.phone(this)) {
                if(active) PhoneUi.bold(tabs[i]); else PhoneUi.regular(tabs[i]);
            }
        }
        clear.setVisibility(search.length()==0?View.GONE:View.VISIBLE);
        empty.setText(reading?"":query.isEmpty()?"No packages to show":"No matching packages\nTry a shorter name or refresh the index.");
        shown.clear();
        if(query.isEmpty()){
            if(tab==3)shown.addAll(installed.keySet());
            else Collections.addAll(shown,tab==0?POPULAR:tab==1?ANDROID:REVERSE);
        }else{
            for(String name:catalog)if(name.contains(query))shown.add(name);
            for(int i=0;i<DETAILS.length;i++)if(DETAILS[i].toLowerCase(Locale.ROOT).contains(query)&&!shown.contains(ANDROID[i]))shown.add(ANDROID[i]);
            for(int i=0;i<REV_DETAILS.length;i++)if((REVERSE[i].contains(query)||REV_DETAILS[i].toLowerCase(Locale.ROOT).contains(query))&&!shown.contains(REVERSE[i]))shown.add(REVERSE[i]);
            if(shown.remove(query))shown.add(0,query);
        }
        adapter.notifyDataSetChanged();list.setSelection(0);
        if(!busy)status.setText(!query.isEmpty()?shown.size()+(shown.size()==1?" result":" results"):
            tab==1?(PhoneUi.phone(this)?"CLI tools · SDK platform excluded":"Android command-line tools   ·   SDK platform not included"):
            tab==2?(PhoneUi.phone(this)?"Reverse engineering presets":"Reverse engineering presets (radare2 · frida-tools · apktool · REA)"):
            tab==3?installed.size()+" installed packages":java.text.NumberFormat.getIntegerInstance().format(catalog.size())+" searchable packages   ·   "+installed.size()+" installed");
    }
    private void select(String pkg){
        if(isPreset(pkg)){
            confirmPreset(pkg);
            return;
        }
        if(!installed.containsKey(pkg)){confirm(pkg,false);return;}
        String[] options=Arrays.asList(POPULAR).contains(pkg)||Arrays.asList(ANDROID).contains(pkg)||Arrays.asList(REVERSE).contains(pkg)?
            new String[]{"Update","Preview removal"}:new String[]{"Update"};
        new AlertDialog.Builder(this).setTitle(pkg+"  "+installed.get(pkg)).setItems(options,(d,i)->{
            if(i==0)confirm(pkg,true);else execute("Preview","preview",pkg);
        }).setNegativeButton("Cancel",null).show();
    }
    private void confirmPreset(String pkg){
        String title="re-preset-all".equals(pkg)?"Install RE Stack (radare2 + frida-tools + apktool)?":"Setup "+pkg+"?";
        String msg="re-preset-all".equals(pkg)?
            "Installs radare2, binutils, gdb, Python3/pip + frida-tools, and OpenJDK17 + apktool JAR inside Alpine.":
            "frida-tools".equals(pkg)?"Installs Python3/pip/build-base and pip package `frida-tools`.":
            "apktool".equals(pkg)?"Installs OpenJDK17 headless + curl and fetches latest Apktool JAR to /usr/local/bin/apktool.":
            "Installs Node.js/npm + `rea-agents` CLI and registers the `rea` MCP server in OpenCode.";
        new AlertDialog.Builder(this).setTitle(title).setMessage(msg)
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Install",(d,w)->runPreset(pkg)).show();
    }
    private static String presetScript(String id){
        String apktoolStep="mkdir -p /usr/local/bin && url=$(curl -fsSL https://api.github.com/repos/iBotPeaches/Apktool/releases/latest "
                + "| grep -Eo '\"browser_download_url\":[[:space:]]*\"[^\"]+apktool[^\"]*\\.jar\"' | head -n 1 | cut -d'\"' -f4) "
                + "&& test -n \"$url\" && curl -fsSL \"$url\" -o /usr/local/bin/apktool.jar "
                + "&& printf '#!/bin/sh\\nexec java -jar /usr/local/bin/apktool.jar \"$@\"\\n' > /usr/local/bin/apktool "
                + "&& chmod +x /usr/local/bin/apktool && apktool --version";
        String fridaStep="python3 -m pip install --break-system-packages --upgrade frida-tools && frida --version";
        switch(id){
            case "apktool":
                return "set -e; /bin/sh /opt/alpine-online/apk-online --progress-fd 2 add openjdk17-jre-headless curl; " + apktoolStep;
            case "frida-tools":
                return "set -e; /bin/sh /opt/alpine-online/apk-online --progress-fd 2 add python3 py3-pip python3-dev build-base; " + fridaStep;
            case "rea-agents":
                return "set -e; /bin/sh /opt/alpine-online/apk-online --progress-fd 2 add nodejs npm git python3; npm install -g rea-agents && rea --version";
            default:
                return "set -e; /bin/sh /opt/alpine-online/apk-online --progress-fd 2 add radare2 binutils gdb python3 py3-pip python3-dev build-base openjdk17-jre-headless curl; "
                        + apktoolStep + "; " + fridaStep;
        }
    }
    private void runPreset(String id){
        if(busy)return;
        String labelTitle="re-preset-all".equals(id)?"RE Stack":id;
        startTask("Setting up "+labelTitle);
        terminal.begin(new String[]{"preset",id});log.setVisibility(View.VISIBLE);
        worker.execute(()->{
            StringBuilder out=new StringBuilder();
            try{
                ProcessBuilder pb=AlpineSession.buildProcess(getApplicationContext());
                List<String> cmd=pb.command();cmd.remove(0);
                cmd.subList(cmd.indexOf("/bin/sh"),cmd.size()).clear();
                Collections.addAll(cmd,"/bin/sh","-c",presetScript(id));
                Process child=pb.start();child.getOutputStream().close();
                try(BufferedReader reader=new BufferedReader(new InputStreamReader(child.getInputStream()))){
                    String line;while((line=reader.readLine())!=null){
                        if(out.length()<32000)out.append(line).append('\n');
                        terminal.append(line);
                    }
                }
                int result=child.waitFor();
                if(result==0&&"rea-agents".equals(id)){
                    AlpineMcpServer.saveCustomServer(getApplicationContext(),"rea",false,"rea --mcp");
                }
                ui(()->{
                    terminal.end(result);finishTask();
                    if(result!=0){error(out.toString());load();}
                    else{note(labelTitle+" ready");load();}
                });
            }catch(Exception e){ui(()->{terminal.append(e.toString());terminal.end(-1);finishTask();error(e.toString());});}
        });
    }
    private void confirm(String pkg,boolean upgrade){
        String verb=upgrade?"Update":"Install";
        new AlertDialog.Builder(this).setTitle(verb+" "+pkg+"?")
            .setMessage("Alpine will download this package and required dependencies from your configured repositories.")
            .setNegativeButton("Cancel",null).setPositiveButton(verb,(d,w)->execute(verb,upgrade?"upgrade":"add",pkg)).show();
    }
    private void startTask(String title){
        progress.setVisibility(View.VISIBLE);empty.setText("");busy=true;adapter.notifyDataSetChanged();refresh.setEnabled(false);list.setEnabled(false);status.setText(title);
        log.setVisibility(View.GONE);
    }
    private void finishTask(){
        progress.setVisibility(View.GONE);busy=false;reading=false;refresh.setEnabled(true);list.setEnabled(true);log.setVisibility(View.GONE);filter();
    }
    private void ui(Runnable f){runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())f.run();});}
    private interface Line{void accept(String line);}
    private int apk(Line output,String...args)throws Exception{
        ProcessBuilder pb=AlpineSession.buildProcess(getApplicationContext());
        List<String> cmd=pb.command();cmd.remove(0);
        cmd.subList(cmd.indexOf("/bin/sh"),cmd.size()).clear();
        Collections.addAll(cmd,"/bin/sh","/opt/alpine-online/apk-online");
        Collections.addAll(cmd,args);
        Process child=pb.start();child.getOutputStream().close();
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(child.getInputStream()))){
            String line;while((line=reader.readLine())!=null)output.accept(line);
        }
        return child.waitFor();
    }
    private void load(){
        reading=true;startTask("Reading Alpine packages…");
        worker.execute(()->{
            try{
                TreeMap<String,String> found=new TreeMap<>();
                TreeSet<String> all=new TreeSet<>();
                if(apk(line->{
                    int i=line.indexOf(' ');
                    if(i>0&&NAME.matcher(line.substring(0,i)).matches())found.put(line.substring(0,i),line.substring(i+1));
                },"--no-network","list","--manifest","-I")!=0)throw new IOException("Cannot read installed packages");
                apk(line->{if(NAME.matcher(line).matches())all.add(line);},"--no-network","list","-q");
                File root=new File(getFilesDir(),"rootfs");
                boolean hasApktool=new File(root,"usr/local/bin/apktool").exists();
                boolean hasFrida=new File(root,"usr/bin/frida").exists()||new File(root,"usr/local/bin/frida").exists();
                boolean hasRea=new File(root,"usr/local/bin/rea").exists()||new File(root,"usr/bin/rea").exists();
                if(hasApktool)found.put("apktool","jar");
                if(hasFrida)found.put("frida-tools","pip");
                if(hasRea)found.put("rea-agents","npm");
                if(hasApktool&&hasFrida&&found.containsKey("radare2"))found.put("re-preset-all","ready");
                all.addAll(found.keySet());Collections.addAll(all,POPULAR);Collections.addAll(all,ANDROID);Collections.addAll(all,REVERSE);
                ui(()->{installed.clear();installed.putAll(found);catalog.clear();catalog.addAll(all);finishTask();
                    if(all.size()<500)status.setText("Tap Refresh to load repository indexes.");});
            }catch(Exception e){ui(()->{finishTask();status.setText("Load failed · "+e.getMessage());});}
        });
    }
    private void execute(String title,String op,String pkg){
        if(busy||pkg!=null&&!NAME.matcher(pkg).matches())return;
        boolean preview=op.equals("preview");
        String[] args=pkg==null?new String[]{"--verbose","--progress-fd","2","update"}:
            preview?new String[]{"del","--simulate",pkg}:
            op.equals("del")?new String[]{op,pkg}:new String[]{"--progress-fd","2",op,pkg};
        startTask(title+(pkg==null?"":" · "+pkg));
        terminal.begin(args);log.setVisibility(View.VISIBLE);
        worker.execute(()->{
            StringBuilder out=new StringBuilder();
            try{
                int result=apk(line->{
                    if(out.length()<32000)out.append(line).append('\n');
                    terminal.append(line);
                },args);
                ui(()->{
                    terminal.end(result);finishTask();
                    if(result!=0){error(out.toString());load();}
                    else if(preview&&out.indexOf("not removed")>=0){
                        new AlertDialog.Builder(this).setTitle("Required by another package")
                            .setMessage(out.toString()).setPositiveButton("Close",null).show();
                    }
                    else if(preview){
                        if(out.length()>=32000){error("Removal preview too large. Use Alpine to review dependencies.");return;}
                        new AlertDialog.Builder(this).setTitle("Remove "+pkg+"?").setMessage(out.toString())
                            .setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->execute("Remove","del",pkg)).show();
                    }else{note(title+" complete");load();}
                });
            }catch(Exception e){ui(()->{terminal.append(e.toString());terminal.end(-1);finishTask();error(e.toString());});}
        });
    }
    @Override protected void onDestroy(){
        if(terminal!=null)terminal.close();
        super.onDestroy();
    }
    private void error(String msg){
        new AlertDialog.Builder(this).setTitle("Package operation failed").setMessage(msg).setPositiveButton("Close",null).show();
    }
    @Override public void onBackPressed(){
        if(busy&&!reading){note("Wait for the package operation to finish");return;}
        super.onBackPressed();
    }
}
