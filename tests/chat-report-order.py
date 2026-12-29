"""Run the actual history decoder on synthetic interleaved OpenCode parts."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

source=Path('src/dev/aiwolfie/alpineterm/OpenCodeBridge.java').read_text()
decoder=source[source.index('    private JSONArray decodeHistory('):source.index('    private String resolveOrCacheUserFile(')]
program="""
import java.util.*;
class OrderCheck {
    static class JSONObject extends HashMap<String,Object> {
        JSONObject(){}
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
        JSONArray put(Object item){add(item);return this;}
        int length(){return size();}
        JSONObject optJSONObject(int n){return (JSONObject)get(n);}
    }
    String resolveOrCacheUserFile(JSONObject f,String id,int i){throw new AssertionError();}
    JSONObject toolPartToCard(JSONObject part){return part;}
"""+decoder+"""
    public static void main(String[] args) throws Exception {
        JSONObject message=new JSONObject("assistant","");
        JSONArray parts=new JSONArray();
        for(int i=1;i<=3;i++){
            parts.put(new JSONObject("reasoning","step "+i));
            parts.put(new JSONObject("tool","command "+i));
            parts.put(new JSONObject("text","report "+i));
        }
        message.put("content",parts);
        JSONArray rows=new OrderCheck().decodeHistory(new JSONArray().put(message));
        assert rows.size()==9;
        for(int i=0;i<9;i++){
            JSONArray row=(JSONArray)rows.get(i);
            assert row.get(0).equals(new String[]{"thought","tool_card","reply"}[i%3]);
            if(i%3==2) assert row.get(1).equals("report "+(i/3+1));
        }
        System.out.println("Saved transcript preserved all three interleaved work/report pairs");
    }
}
"""
with TemporaryDirectory() as temp:
    path=Path(temp)/"OrderCheck.java"
    path.write_text(program)
    subprocess.run(["java","-ea",path],check=True)
