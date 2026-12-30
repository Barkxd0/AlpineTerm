"""Exercise prompt assembly with a fake Android preferences store."""
from pathlib import Path
import tempfile, subprocess
src=Path('src/dev/aiwolfie/alpineterm')
brain=(src/'ProjectBrain.java').read_text()
method=brain[brain.index('    String augment('):brain.index('    static String digest(')]
assert 'ProjectBrain.get(app).augment(dir,original)' in (src/'ChatTurn.java').read_text()
queue=(src/'AgentQueue.java').read_text()
assert 'store.augment(project,prompt)' in queue and 'ollama(text)' in queue and 'model,text,Collections.emptyList()' in queue
program='''package dev.aiwolfie.alpineterm;
import java.util.*;
class ContextRun {
    static class SharedPreferences extends HashMap<String,Object>{
        String getString(String k,String d){return (String)getOrDefault(k,d);}
        boolean getBoolean(String k,boolean d){return d;}
        Map<String,Object> getAll(){return this;}
    }
    final SharedPreferences local=new SharedPreferences(),global=new SharedPreferences();
    SharedPreferences prefs(){return local;}
    ContextRun app=this;
    SharedPreferences getSharedPreferences(String name,int mode){assert name.equals(GlobalRules.STORE);return global;}
    static class Cursor implements AutoCloseable{public void close(){} boolean moveToNext(){return false;} String getString(int i){return "";}}
    Cursor rows(String a,String b){return new Cursor();}
    String index(String a,String b){return "";}
    static class android{static class util{static class Log{static void w(String a,String b){}}}}
'''+method+'''
    public static void main(String[] args){
        ContextRun app=new ContextRun();
        assert app.augment("/root","question").equals("question");
        app.local.put("instructions:/one","local rules");
        app.global.put("name0","AGENTS.md");
        app.global.put("text0","global rules");
        app.global.put("on0",true);
        for(String dir:new String[]{"/one","/two"}){
            String s=app.augment(dir,"question");
            assert s.startsWith("question\\n\\n[Alpine project context]\\n");
            assert s.contains("global rules");
            assert s.contains("local rules")==dir.equals("/one");
        }
        app.global.put("on0",false);
        assert app.augment("/two","question").equals("question");
        System.out.println("Shared chat and queue context, project separation and disabled fallback passed");
    }
}
'''
with tempfile.TemporaryDirectory() as folder:
    f=Path(folder)/'ContextRun.java'
    f.write_text(program)
    subprocess.run(['javac','--release','11','-d',folder,f,src/'GlobalRules.java',src/'ContextDigest.java'],check=True)
    subprocess.run(['java','-ea','-cp',folder,'dev.aiwolfie.alpineterm.ContextRun'],check=True)
