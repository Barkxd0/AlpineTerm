"""Run the actual history decoder on synthetic interleaved OpenCode parts."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

source=Path('src/dev/aiwolfie/alpineterm/OpenCodeBridge.java').read_text()
decoder=source[source.index('    private JSONArray decodeHistory('):source.index('    private String resolveOrCacheUserFile(')]
footer=Path('src/dev/aiwolfie/alpineterm/ReplyFooter.java').read_text()
footer="static "+footer[footer.index("final class ReplyFooter"):]
start=source.index('                    if ("session.step.started".equals(type))')
events=source[start:source.index('                    } else if ("session.tool.input.started"',start)]+'}'
base=Path('src/dev/aiwolfie/alpineterm')
state=(base/'ReplyState.java').read_text().split('final class ReplyState',1)[1]
health=(base/'ChatHealth.java').read_text().split('final class ChatHealth',1)[1]
program="""
import java.util.*;
import java.io.File;
import java.nio.file.Files;
class OrderCheck {
    static class JSONObject extends HashMap<String,Object> {
        JSONObject(){}
        boolean isNull(String key){return get(key)==null;}
        int optInt(String key,int fallback){return (int)getOrDefault(key,fallback);}
        JSONObject(String type,String text){put("type",type);put("text",text);}
        String optString(String key){return optString(key,"");}
        String optString(String key,String fallback){return (String)getOrDefault(key,fallback);}
        long optLong(String key,long fallback){return (long)getOrDefault(key,fallback);}
        long optLong(String key){return optLong(key,0);}
        boolean has(String key){return containsKey(key);}
        JSONArray optJSONArray(String key){return (JSONArray)get(key);}
        JSONObject optJSONObject(String key){return (JSONObject)get(key);}
    }
    static class JSONArray extends ArrayList<Object> {
        String optString(int n){return optString(n,"");}
        String optString(int n,String fallback){return n<size() && get(n)!=null ? (String)get(n) : fallback;}
        JSONArray optJSONArray(int n){return (JSONArray)get(n);}
        JSONArray put(int i,Object value){while(size()<=i)add(null);set(i,value);return this;}
        JSONArray put(Object item){add(item);return this;}
        int length(){return size();}
        JSONObject optJSONObject(int n){return (JSONObject)get(n);}
    }
    String resolveOrCacheUserFile(JSONObject f,String id,int i){throw new AssertionError();}
    JSONObject toolPartToCard(JSONObject part){return part;}
    static class JSONException extends Exception {}
"""+footer+decoder+"""
    static final class ReplyState """+state+"""
    static final class ChatHealth """+health+"""
    static class SessionService {static boolean chatVisible=true;}
    static void stream() throws Exception {
        List<String> result=new ArrayList<>();
        java.util.function.BiConsumer<String,String> event=(k,v)->result.add(k.equals("thought")?k:k+" "+v);
        Map<String,StringBuilder> textBuffers=new HashMap<>(),reasoningBuffers=new HashMap<>();
        Map<String,Long> reasoningStarts=new HashMap<>();
        Map<String,String> lastFlushedByMsg=new HashMap<>();
        boolean sawAnswer=false;
        long lastPaint=0,now=100;
        ChatHealth.Events endings=new ChatHealth.Events();
        for(String stepType:new String[]{"text.delta","reasoning.delta","reasoning.ended","text.delta","text.ended"}){
            String type="session."+stepType;
            JSONObject data=new JSONObject("","I'm doing well");
            data.put("assistantMessageID","a");
            data.put("delta",stepType.startsWith("reasoning")?"step":textBuffers.isEmpty()?"I":"'m doing well");
"""+events+"""
        }
        assert result.equals(Arrays.asList("thought","stream I'm doing well","reply I'm doing well")):result;
        System.out.println("Interleaved reasoning and text produced one complete reply");
    }
    public static void main(String[] args) throws Exception {
        stream();
        JSONObject message=new JSONObject("assistant","");
        JSONArray parts=new JSONArray();
        for(int i=1;i<=3;i++){
            parts.put(new JSONObject("reasoning","step "+i));
            parts.put(new JSONObject("tool","command "+i));
            parts.put(new JSONObject("text","report "+i));
        }
        message.put("content",parts);
        JSONObject ref=new JSONObject();
        ref.put("id","first");
        ref.put("providerID","provider");
        message.put("model",ref);
        JSONArray rows=new OrderCheck().decodeHistory(new JSONArray().put(message));
        assert rows.size()==9;
        for(int i=0;i<9;i++){
            JSONArray row=(JSONArray)rows.get(i);
            assert row.get(0).equals(new String[]{"thought","tool_card","reply"}[i%3]);
            if(i%3==2) assert row.get(1).equals("report "+(i/3+1));
        }
        assert rows.optJSONArray(2).size()==2 && rows.optJSONArray(5).size()==2;
        assert rows.optJSONArray(8).optString(3).equals("provider/first");
        JSONObject next=new JSONObject("assistant","");
        JSONObject second=new JSONObject();
        second.put("id","second");
        next.put("model",second);
        next.put("content",new JSONArray().put(new JSONObject("text","I"))
                .put(new JSONObject("reasoning","step")).put(new JSONObject("text","I'm doing well")));
        rows=new OrderCheck().decodeHistory(new JSONArray().put(message).put(new JSONObject("user","hello")).put(next));
        assert rows.size()==12;
        assert rows.optJSONArray(8).optString(3).equals("provider/first");
        assert rows.optJSONArray(10).optString(0).equals("thought");
        assert rows.optJSONArray(11).optString(1).equals("I'm doing well");
        assert rows.optJSONArray(11).optString(3).equals("second");
        assert ReplyFooter.finish(rows,"wrong")==null;
        rows=new OrderCheck().decodeHistory(new JSONArray().put(message).put(next));
        assert rows.optJSONArray(8).size()==2 && rows.optJSONArray(10).optString(3).equals("second");
        System.out.println("Saved transcript preserved all three interleaved work/report pairs");
    }
}
"""
with TemporaryDirectory() as temp:
    path=Path(temp)/"OrderCheck.java"
    path.write_text(program)
    subprocess.run(["java","-ea",path],check=True)
