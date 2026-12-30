package dev.aiwolfie.alpineterm;

import android.content.Context;
import java.io.*;
import java.util.*;
import java.util.function.BiConsumer;

// Host doubles for ChatRunner. Compile this test separately from the Android app.
class OpenCodeBridge {
    static final class BeforePromptDisconnect extends IOException {}
    static final OpenCodeBridge instance=new OpenCodeBridge();
    static OpenCodeBridge get(Context ctx) {return instance;}
    int attempts,posts;
    void abort(String sid,String dir) {}
    void send(String sid,String dir,String agent,String model,String prompt,List<String> files,
              BiConsumer<String,String> updates, Approvals approvals) throws IOException {
        attempts++;
        if(attempts>1) assert "ses_saved".equals(sid);
        updates.accept("session","ses_saved");
        if("retry".equals(prompt) && attempts==1 || "offline".equals(prompt))
            throw new BeforePromptDisconnect();
        posts++;
        if("lost".equals(prompt)) throw new EOFException("Lost connection after submit");
        updates.accept("reply","ok");
    }
}
class OpenCodePatch {
    static String guestBinary(Context c){throw new AssertionError();}
    static List<String> prootPrefix(Context c){throw new AssertionError();}
    static ProcessBuilder guestBuilder(Context c,List<String> a){throw new AssertionError();}
}
// The linked tests must never enter the standalone terminal path.
class AlpineMcpServer {
    static AlpineMcpServer get(Context c){throw new AssertionError();}
    boolean enabled(){throw new AssertionError();}
    void syncConfig(Context c){throw new AssertionError();}
}
class EgressManager {
    static EgressManager get(Context c){throw new AssertionError();}
    static List<String> proxyEnv(Context c){throw new AssertionError();}
    static boolean isQuotaText(String s){throw new AssertionError();}
    boolean canAutoRotate(){throw new AssertionError();}
    static void clearSessionFreeLimits(Context c){throw new AssertionError();}
    interface Listener { void onProgress(String message); void onDone(boolean ok,String message); }
    static class RotateResult { boolean ok; String message; }
    RotateResult rotateBlocking(Context c,boolean reset,Listener listener){throw new AssertionError();}
}
class ProjectStorage {
    static void addBindings(Context c,List<String> a){throw new AssertionError();}
}
public class ChatRetryTest {
    static void run(String mode,int attempts,int posts,boolean error) {
        OpenCodeBridge b=OpenCodeBridge.instance;
        b.attempts=b.posts=0;
        List<String> events=new ArrayList<>();
        ChatRunner runner=new ChatRunner();
        if ("stop".equals(mode)) runner.stop();
        runner.run(null,"/","","build","",mode,Collections.emptyList(),true,(k,v)->events.add(k));
        assert b.attempts==attempts && b.posts==posts : mode;
        assert events.contains("error")==error : events;
        assert Collections.frequency(events,"done")==1 && "done".equals(events.get(events.size()-1));
    }
    public static void main(String[] args) {
        run("retry",2,1,false);
        run("offline",3,0,true);
        run("lost",1,1,true);
        run("stop",0,0,false);
        System.out.println("Pre-submit retry, retry cap, post-submit disconnect and cancellation passed with a bridge double");
    }
}
