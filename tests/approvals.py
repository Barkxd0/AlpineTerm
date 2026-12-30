"""Exercise session rules with minimal host-side JSON containers."""
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory
base=Path("src/dev/aiwolfie/alpineterm")
source=(base/"Approvals.java").read_text()
rules=source[source.index("enum Approvals"):]
program="""
import java.util.*;
class JSONException extends Exception {}
class JSONObject {
    Map<String,String> values=new HashMap<>();
    String get(String key){return values.get(key);}
    public JSONObject put(String k,String v){values.put(k,v);return this;}
}
class JSONArray extends ArrayList<JSONObject>{
    void put(JSONObject item){add(item);}
}
""" + rules + """
class Test {
    static String effect(JSONArray rules,String action){
        String result="config";
        for(JSONObject item:rules){
            assert "*".equals(item.get("resource"));
            if("*".equals(item.get("action")) || action.equals(item.get("action")))
                result=item.get("effect");
        }
        return result;
    }
    public static void main(String[] args)throws Exception{
        assert Approvals.read("unknown")==Approvals.CONFIG;
        for(String agent:new String[]{"build","plan"}){
            assert Approvals.CONFIG.rules(agent).isEmpty();
            JSONArray ask=Approvals.ASK.rules(agent),all=Approvals.ALLOW.rules(agent);
            for(String tool:new String[]{"shell","bash","webfetch","websearch","external_directory"}){
                assert effect(ask,tool).equals("ask");
                assert effect(all,tool).equals("allow");
            }
            assert effect(ask,"read").equals("config");
            assert effect(ask,"edit").equals(agent.equals("plan")?"deny":"ask");
            assert effect(all,"edit").equals(agent.equals("plan")?"deny":"allow");
        }
        System.out.println("Build and Plan approval rules passed");
    }
}
"""
with TemporaryDirectory() as tmp:
    path=Path(tmp)/"Test.java"
    path.write_text(program)
    subprocess.run(["javac","-d",tmp,str(path)],check=True)
    subprocess.run(["java","-ea","-cp",tmp,"Test"],check=True)
