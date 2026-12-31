"""Exercise the Android model preference methods with an in-memory preference store."""
from pathlib import Path
from tempfile import TemporaryDirectory
from subprocess import run
import re

src = Path(__file__).resolve().parents[1]/'src/dev/aiwolfie/alpineterm'
manager = (src/'JailbreakManager.java').read_text()
patch = (src/'OpenCodePatch.java').read_text()
assert '"jb_model"' not in patch.split('static boolean migrateOnAppUpdate')[1].split('static void startBackground')[0]
assert manager.count('putString(KEY_MODEL,') == 2
methods = manager[manager.index('    String selectedModel()'):manager.index('    static String normalizeModelId')]
keys = '\n'.join(re.findall(r'private static final String KEY_(?:MODEL|MODEL_SET_AT|MANUAL_MODEL) = .*?;',manager))
test = """
import java.util.*;
class Selection {
    static class SharedPreferences {
        Map<String,Object> store=new HashMap<>();
        String getString(String k,String d){return (String)store.getOrDefault(k,d);}
        boolean getBoolean(String k,boolean d){return (boolean)store.getOrDefault(k,d);}
        long getLong(String k,long d){return (long)store.getOrDefault(k,d);}
        Editor edit(){return new Editor();}
        class Editor extends HashMap<String,Object>{
            Editor putString(String k,String v){put(k,v);return this;}
            Editor putLong(String k,long v){put(k,v);return this;}
            Editor putBoolean(String k,boolean v){put(k,v);return this;}
            boolean commit(){store.putAll(this);return true;}
        }
    }
    static final String[] FREE_MODELS={"initial"};
    static SharedPreferences app=new SharedPreferences();
    SharedPreferences prefs(SharedPreferences a){return a;}
""" + keys + methods + """
    public static void main(String[] args) throws Exception {
        Selection before=new Selection();
        assert before.recordAutomaticModel("default",1);
        assert before.chooseModel("provider/model#variant");
        Selection after=new Selection();
        assert after.manualModel();
        assert !after.recordAutomaticModel("other",System.currentTimeMillis()+1000);
        assert after.selectedModel().equals("provider/model#variant");
        assert after.chooseModel("different");
        assert after.selectedModel().equals("different");
        assert after.chooseModel(null);
        assert !after.manualModel();
        assert !after.recordAutomaticModel("stale",1);
        assert after.recordAutomaticModel("recent",System.currentTimeMillis()+1);
        assert after.selectedModel().equals("recent");
    }
}
"""
with TemporaryDirectory() as out:
    file=Path(out)/'Selection.java'
    file.write_text(test)
    run(['javac','--release','11',str(file)],check=True)
    run(['java','-ea','-cp',out,'Selection'],check=True)
print("Model preferences survived restart, delayed discovery and manual changes")
