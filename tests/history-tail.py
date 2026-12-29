from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
src=Path('src/dev/aiwolfie/alpineterm/OpenCodeBridge.java').read_text()
methods=src[src.index('    private static volatile RecentHistory'):src.index('    private JSONArray decodeHistory')]
program="""
import java.util.*;
class HistoryTail {
    static class SessionEndpoint {String baseUrl="local";}
    static class JSONObject {
        String id;
        JSONArray data;
        JSONObject(String id){this.id=id;}
        String getString(String key){return id;}
        String optString(String key){return id;}
        JSONArray optJSONArray(String key){return data;}
    }
    static class JSONArray extends ArrayList<JSONObject>{
        int length(){return size();}
        void put(JSONObject row){add(row);}
        JSONObject getJSONObject(int i){return get(i);}
    }
    static long now;
    int full,tail;
    List<JSONObject> server=new ArrayList<>();
    JSONObject requestJson(SessionEndpoint ep,String method,String path,Object body){
        JSONObject page=new JSONObject("");
        page.data=new JSONArray();
        if(path.contains("order=desc")){
            tail++;
            for(int i=server.size()-1;i>=0&&page.data.size()<32;i--)page.data.add(server.get(i));
        }else{full++;page.data.addAll(server);}
        return page;
    }
    void test() throws Exception {
        SessionEndpoint ep=new SessionEndpoint();
        for(int i=0;i<60;i++)server.add(new JSONObject("m"+i));
        assert historyItems(ep,"s").equals(server)&&full==1;
        server.set(59,new JSONObject("m59"));
        server.add(new JSONObject("m60"));
        assert historyItems(ep,"s").equals(server)&&tail==1&&full==1;
        server.remove(55);
        assert historyItems(ep,"s").equals(server)&&full==2;
        assert historyItems(ep,"new").equals(server)&&full==3;
        now=61000;
        assert historyItems(ep,"new").equals(server)&&full==4;
        trimHistory();
        assert historyItems(ep,"new").equals(server)&&full==5;
    }
    public static void main(String[] args)throws Exception{new HistoryTail().test();}
""" +methods.replace("android.os.SystemClock.elapsedRealtime()","now")+"}"
with TemporaryDirectory() as temp:
    file=Path(temp)/'HistoryTail.java'
    file.write_text(program)
    subprocess.run(['java','-ea',str(file)],check=True)
print('History overlap, edited tail, stale IDs, separate sessions, expiry and memory release passed')
