"""Run the actual provider and service against minimal JVM stand-ins for Android."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

base=Path(__file__).resolve().parents[1]
pkg='dev.aiwolfie.alpineterm'
standins={
'android.os.Looper':'public class Looper {public static Looper getMainLooper(){return new Looper();}}',
'android.os.Handler':'''public class Handler {
 public Handler(Looper l){} public void post(Runnable r){r.run();}
 public void postDelayed(Runnable r,long delay){} public void removeCallbacks(Runnable r){}
}''',
'android.content.SharedPreferences':'''public class SharedPreferences {
 public int getInt(String key,int fallback){return fallback;}
 public boolean getBoolean(String key,boolean fallback){return fallback;}
 public SharedPreferences edit(){return this;} public SharedPreferences putBoolean(String key,boolean value){return this;}
 public void apply(){}
}''',
'android.content.Context':'''public class Context {
 public static final int MODE_PRIVATE=0;
 public Context getApplicationContext(){return this;}
 public SharedPreferences getSharedPreferences(String name,int mode){return new SharedPreferences();}
 public static File root; public File getFilesDir(){return root;}
 public Object getContentResolver(){return this;}
 public <T>T getSystemService(Class<T> cls){try{return cls.getConstructor().newInstance();}catch(Exception e){throw new AssertionError(e);}}
 public void startForegroundService(Intent intent){}
}'''.replace('Object getContentResolver','Context getContentResolver').replace(' public static File root;', ' public void notifyChange(Object a,Object b){} public static File root;'),
'android.content.Intent':'''public class Intent {public static final int FLAG_ACTIVITY_SINGLE_TOP=1,FLAG_ACTIVITY_CLEAR_TOP=2,FLAG_ACTIVITY_REORDER_TO_FRONT=4;
 String a;public Intent(Context c,Class<?> cls){} public Intent addFlags(int i){return this;}
 public Intent setAction(String x){a=x;return this;} public String getAction(){return a;}}''',
'android.app.Activity':'''public class Activity extends android.content.Context {public boolean finished; public boolean isDestroyed(){return false;}public void finishAndRemoveTask(){finished=true;}}''',
'android.app.Service':'''public class Service extends android.content.Context {
 public static final int START_NOT_STICKY=1,STOP_FOREGROUND_REMOVE=1;
 public Notification note;
 public void onCreate(){} public void onDestroy(){} public int onStartCommand(android.content.Intent i,int f,int id){return 1;}
 public android.os.IBinder onBind(android.content.Intent i){return null;}
 public void startForeground(int id,Notification n){note=n;} public void stopForeground(int flag){note=null;}public void stopSelf(){}
}''',
'android.app.NotificationManager':'''public class NotificationManager {public static final int IMPORTANCE_LOW=2,IMPORTANCE_NONE=0;
 public static boolean enabled,posted;
 public boolean areNotificationsEnabled(){return enabled;}
 public NotificationChannel getNotificationChannel(String s){return new NotificationChannel(s,s,2);}
 public android.service.notification.StatusBarNotification[] getActiveNotifications(){
 return posted ? new android.service.notification.StatusBarNotification[]{new android.service.notification.StatusBarNotification()} : new android.service.notification.StatusBarNotification[0];}public void createNotificationChannel(NotificationChannel c){}}''',
'android.app.NotificationChannel':'''public class NotificationChannel {public NotificationChannel(String id,String t,int i){}public int getImportance(){return 2;} public void enableVibration(boolean v){} public void setSound(Object s,Object attrs){} public void setShowBadge(boolean b){}}''',
'android.app.PendingIntent':'''public class PendingIntent {
 public static final int FLAG_IMMUTABLE=1,FLAG_UPDATE_CURRENT=2;
 public android.content.Intent intent;
 public static PendingIntent getActivity(Object a,int b,android.content.Intent i,int f){return getService(a,b,i,f);}
 public static PendingIntent getService(Object a,int b,android.content.Intent i,int f){PendingIntent p=new PendingIntent();p.intent=i;return p;}
}''',
'android.app.Notification':'''public class Notification {
 public static final int FOREGROUND_SERVICE_IMMEDIATE=1;public static final String CATEGORY_SERVICE="service"; public String text;public Map<String,PendingIntent> buttons=new HashMap<>();
 public static class Action{String name;PendingIntent pi; public static class Builder{
 Action a=new Action();public Builder(int i,String n,PendingIntent p){a.name=n;a.pi=p;}public Action build(){return a;}}}
 public static class Builder{Notification n=new Notification();public Builder(Object c,String channel){}
 public Builder addAction(Action a){n.buttons.put(a.name,a.pi);return this;}public Builder setContentText(String t){n.text=t;return this;}
 public Notification build(){return n;}'''+''.join('public Builder set'+k+'(Object o){return this;}' for k in 'SmallIcon Color Category Ongoing ShowWhen OnlyAlertOnce ContentIntent ContentTitle ForegroundServiceBehavior'.split())+'}}',
'android.os.PowerManager':'''public class PowerManager {public static final int PARTIAL_WAKE_LOCK=1;public static WakeLock last;
 public WakeLock newWakeLock(int type,String tag){return last=new WakeLock();}
 public static class WakeLock {boolean held;public boolean isHeld(){return held;}public void setReferenceCounted(boolean b){}
 public void acquire(){held=true;}public void release(){assert held;held=false;}}}''',
 'android.service.notification.StatusBarNotification':'public class StatusBarNotification {public int getId(){return 184;}}',
'android.os.Build':'public class Build {public static class VERSION {public static int SDK_INT=35;}}',
'android.os.IBinder':'public interface IBinder {}',
'android.os.CancellationSignal':'public class CancellationSignal{public void throwIfCanceled(){}}',
'android.os.ParcelFileDescriptor':'''public class ParcelFileDescriptor{public File file;public static int parseMode(String s){return 0;}
 public static ParcelFileDescriptor open(File f,int m){ParcelFileDescriptor p=new ParcelFileDescriptor();p.file=f;return p;}}''',
'android.util.Log':'public class Log {public static void w(Object...items){}}',
'android.database.Cursor':'public interface Cursor{}',
'android.database.MatrixCursor':'''public class MatrixCursor implements Cursor {
 public List<Map<String,Object>> rows=new ArrayList<>(); public MatrixCursor(String[] cols){}
 public Row newRow(){Row r=new Row();rows.add(r);return r;}public static class Row extends HashMap<String,Object>{
 public Row add(String k,Object v){put(k,v);return this;}} public void setNotificationUri(Object a,Object b){}
}''',
'android.provider.DocumentsContract':'''public class DocumentsContract{
 public static String buildRootsUri(String s){return s;}public static String buildChildDocumentsUri(String a,String b){return b;}
 public static class Document{public static final int FLAG_DIR_SUPPORTS_CREATE=1,FLAG_SUPPORTS_WRITE=2,FLAG_SUPPORTS_RENAME=4,FLAG_SUPPORTS_DELETE=8;
 public static final String MIME_TYPE_DIR="dir",COLUMN_DOCUMENT_ID="id",COLUMN_DISPLAY_NAME="name",COLUMN_MIME_TYPE="mime",COLUMN_FLAGS="flags",COLUMN_SIZE="size",COLUMN_LAST_MODIFIED="time";}
 public static class Root{public static final int FLAG_LOCAL_ONLY=1,FLAG_SUPPORTS_CREATE=2,FLAG_SUPPORTS_IS_CHILD=4;
 public static final String COLUMN_ROOT_ID="root",COLUMN_DOCUMENT_ID="id",COLUMN_TITLE="title",COLUMN_SUMMARY="summary",COLUMN_ICON="icon",COLUMN_FLAGS="flags",COLUMN_MIME_TYPES="mime",COLUMN_AVAILABLE_BYTES="space";}}''',
'android.provider.DocumentsProvider':'''import android.database.Cursor;public abstract class DocumentsProvider{
 public android.content.Context getContext(){return new android.content.Context();}
 public abstract boolean onCreate(); public abstract Cursor queryRoots(String[] p);
 public abstract Cursor queryDocument(String i,String[] p)throws FileNotFoundException;
 public abstract Cursor queryChildDocuments(String i,String[] p,String s)throws FileNotFoundException;
 public abstract boolean isChildDocument(String a,String b);
 public abstract android.os.ParcelFileDescriptor openDocument(String id,String mode,android.os.CancellationSignal c)throws FileNotFoundException;
 public abstract String createDocument(String dir,String type,String name)throws FileNotFoundException;
 public abstract String renameDocument(String id,String name)throws FileNotFoundException;
 public abstract void deleteDocument(String id)throws FileNotFoundException;}''',
'android.webkit.MimeTypeMap':'public class MimeTypeMap{public static MimeTypeMap getSingleton(){return new MimeTypeMap();}public String getMimeTypeFromExtension(String ext){return null;}}',
'android.R':'public class R{public static class drawable {public static final int ic_menu_close_clear_cancel=1,ic_lock_idle_charging=2;}}',
pkg+'.R':'''class R{static class drawable {static final int icon=1,terminal_status=2;}}
 class ProjectStorage {static File projects(android.content.Context c){return new File(c.getFilesDir(),"Projects");}}
 class AgentQueue {static boolean busy;} class ChatTurn {void checkpoint(){} void stop(){}}
 class ChatActivity extends android.app.Activity {}
 class OpenCodeBridge {
 static boolean isInstalling(){return false;} static void shutdown(){}
 static void stopServiceAsync(android.content.Context c,Runnable done){done.run();}
 }
 class AlpineSession {String openCodeId,chatKey;boolean closed;void close(){closed=true;SessionService.unregister(this);}}
 class MainActivity extends android.app.Activity {}''',
pkg+'.Checks':'''import java.nio.file.*;import android.database.MatrixCursor;import android.os.PowerManager;
public class Checks {
 public static void main(String[] args)throws Exception {
  Path temp=Paths.get(args[0]);android.content.Context.root=temp.toFile();
  Path home=Files.createDirectories(temp.resolve("rootfs/root"));
  Files.createDirectories(home.resolve("storage"));Files.createDirectories(temp.resolve("Projects"));
  Files.createSymbolicLink(home.resolve("storage/projects"),Paths.get("/mnt/android-projects"));
  Files.createSymbolicLink(home.resolve("escape"),temp);
  AlpineDocuments docs=new AlpineDocuments();
  assert ((MatrixCursor)docs.queryRoots(null)).rows.get(0).get("title").equals("Alpine");
  String folder=docs.createDocument("home:","dir","My project");
  String file=docs.createDocument(folder,"text/plain","hello.txt");
  Files.writeString(docs.openDocument(file,"w",null).file.toPath(),"tested");
  assert docs.isChildDocument("home:",file)&&docs.isChildDocument(folder,file);
  assert !docs.isChildDocument(folder,"home:My project 2/hello.txt");
  assert ((MatrixCursor)docs.queryChildDocuments(folder,null,null)).rows.size()==1;
  String rename=docs.renameDocument(file,"renamed.txt");
  assert Files.readString(docs.openDocument(rename,"r",null).file.toPath()).equals("tested");
  docs.deleteDocument(rename);docs.deleteDocument(folder);
  String shared=docs.createDocument("home:storage/projects","text/plain","example.txt");
  assert Files.exists(temp.resolve("Projects/example.txt"));docs.deleteDocument(shared);
  for(String s:new String[]{"home:../root","home:escape","home:escape/Projects","home:/etc","home:storage/projects/..","bad:"}){
    try{docs.queryDocument(s,null);throw new AssertionError(s);}catch(FileNotFoundException expected){}
  }
  System.out.println("Picker root, listing, create, read, write, rename, delete, Projects mapping, invalid paths passed");
  MainActivity a=new MainActivity();AlpineSession one=new AlpineSession(),two=new AlpineSession();
  SessionService svc=new SessionService(); SessionService.register(one,a);svc.onCreate();svc.onStartCommand(null,0,1);
  assert svc.note.text.equals("1 session");
  svc.note=null;
  SessionService.restoreNotification();assert svc.note==null;
  android.app.NotificationManager.enabled=true;
  SessionService.restoreNotification();assert svc.note.text.equals("1 session");
  android.app.NotificationManager.posted=true;
  android.app.Notification existing=svc.note;
  SessionService.restoreNotification();assert svc.note==existing;
  System.out.println("Disabled, newly allowed, missing and already posted notification checks passed");
  SessionService.register(two,a);assert svc.note.text.equals("2 sessions");
  for(String button:new String[]{"Stay awake","Release wake lock","Stay awake"}){
    svc.onStartCommand(svc.note.buttons.get(button).intent,0,2);
    assert PowerManager.last.isHeld()==button.equals("Stay awake");
  }
  svc.onStartCommand(svc.note.buttons.get("Exit").intent,0,3);
  assert svc.note==null && !PowerManager.last.isHeld() && a.finished && one.closed && two.closed;
  svc.onDestroy();
  System.out.println("Session counts, notification actions, Exit and lock cleanup passed");
 }
}'''
}
with TemporaryDirectory() as work:
    root=Path(work)
    for name,source in standins.items():
        folder,cls=name.rsplit('.',1)
        (root/(cls+'.java' if name!='android.R' else 'android/R.java')).parent.mkdir(exist_ok=True)
        (root/(cls+'.java' if name!='android.R' else 'android/R.java')).write_text('package '+folder+';import java.io.*;import java.util.*;'+source)
    files=list(root.rglob('*.java'))+[base/'src/dev/aiwolfie/alpineterm'/f for f in ['SessionService.java','AlpineDocuments.java']]
    subprocess.run(['javac','-d',root,*files],check=True)
    subprocess.run(['java','-ea','-cp',root,pkg+'.Checks',root],check=True)
