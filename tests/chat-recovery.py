"""Exercise the bridge recovery loop with a virtual clock and synthetic session history."""
from pathlib import Path
import subprocess
import tempfile

src=Path("src/dev/aiwolfie/alpineterm")
bridge=(src/"OpenCodeBridge.java").read_text()
loop=bridge[bridge.index("    private boolean recoverReply("):bridge.index("    void abort(",bridge.index("    private boolean recoverReply("))]
loop=bridge[bridge.index("    private String completedTurn("):bridge.index("    private static boolean transportLoss(")]+loop
loop=loop.replace("android.os.SystemClock.elapsedRealtime()","now").replace("Thread.sleep(500);","tick();")
code="""package dev.aiwolfie.alpineterm;
import java.util.*;
import java.util.function.BiConsumer;
class Recovery {
    static class JSONObject extends HashMap<String,Object> {
        JSONObject(String type){put("type",type);}
        String optString(String k){return optString(k,"");}
        String optString(String k,String def){return (String)getOrDefault(k,def);}
        long optLong(String k,long def){return (long)getOrDefault(k,def);}
        boolean has(String key){return containsKey(key);}
        JSONArray optJSONArray(String key){return (JSONArray)get(key);}
        JSONObject optJSONObject(String k){return (JSONObject)get(k);}
    }
    static class JSONArray extends ArrayList<Object> {
        int length(){return size();}
        JSONObject optJSONObject(int i){return (JSONObject)get(i);}
        JSONArray optJSONArray(int i){return (JSONArray)get(i);}
        String optString(int i){return (String)get(i);}
    }
    static class Log {static void w(String tag,String msg,Exception e){throw new AssertionError(e);}}
    static class SessionEndpoint {}
    final String TAG="test";
    Map<String,Boolean> abortedSessions=new HashMap<>();
    long now;
    String mode;
    int recovered, reads;
    void tick(){now+=500;if(mode.equals("cancel") && now>=12000) abortedSessions.put("s",true);}
    SessionEndpoint ensureEndpoint(){return new SessionEndpoint();}
    JSONObject requestJson(SessionEndpoint ep,String method,String url,Object body) {
        assert method.equals("GET") && body==null;
        JSONObject response=new JSONObject("");
        if(url.endsWith("/active")){
            JSONObject active=new JSONObject("");
            if(mode.equals("active")) active.put("s",true);
            response.put("data",active);
        } else {
            assert url.endsWith("order=desc&limit=1");
            JSONArray items=new JSONArray();
            JSONObject last=new JSONObject("idle");
            last.put("outcome",mode.equals("failed")?"failed":"success");
            items.add(last);
            response.put("data",items);
        }
        return response;
    }
    JSONArray historyItems(SessionEndpoint ep,String sid) {
        reads++;
        JSONArray items=new JSONArray();
        if(mode.equals("offline")) return items;
        JSONObject user=new JSONObject("user");
        user.put("text",mode.equals("other")?"other":"question");
        user.put("created",mode.equals("stale")?1L:101L);
        items.add(user);
        if(now>=600000 || mode.equals("stale") || mode.equals("other")) {
            JSONObject end=new JSONObject("idle");
            end.put("outcome","success");
            items.add(end);
        }
        return items;
    }
    JSONArray decodeHistory(JSONArray data){
        JSONArray rows=new JSONArray(), reply=new JSONArray();
        reply.add("reply"); rows.add(reply); return rows;
    }
"""+loop+"""
    void verify(String scenario) throws Exception {
        mode=scenario;
        boolean ok=recoverReply("s","",100,"question",(kind,value)->{
            if(kind.equals("recovered")) recovered++;
            else assert kind.equals("activity");
        });
        assert ok==mode.equals("slow");
        assert recovered==(ok?1:0);
        if(ok) assert now>=600000 && reads>8;
        else if(mode.equals("cancel")) assert now==12000;
        else assert reads==8;
    }
    public static void main(String[] args) throws Exception {
        for(String s:new String[]{"slow","stale","other","offline","cancel"}) new Recovery().verify(s);
        for(String s:new String[]{"slow","active","stale","failed","other","offline"}) {
            Recovery r=new Recovery();
            r.now=700000;
            r.mode=s;
            String snapshot=r.completedTurn(r.ensureEndpoint(),"s","",100,"question");
            assert (snapshot!=null)==s.equals("slow") : s;
            if(s.equals("active") || s.equals("failed")) assert r.reads==0;
        }
        System.out.println("Missed completion checks passed");
        System.out.println("Recovery loop passed for delayed completion, repeated prompts, unrelated history, offline and cancellation");
    }
}
"""
with tempfile.TemporaryDirectory() as tmp:
    file=Path(tmp)/"Recovery.java"
    file.write_text(code)
    subprocess.run(["javac","--release","11","-d",tmp,file,src/"ReplyState.java"],check=True)
    subprocess.run(["java","-ea","-cp",tmp,"dev.aiwolfie.alpineterm.Recovery"],check=True)
